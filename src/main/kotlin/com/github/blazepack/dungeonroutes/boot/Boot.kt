package com.github.blazepack.dungeonroutes.boot

import com.github.synnerz.devonian.Devonian
import com.github.synnerz.devonian.features.dungeons.map.DungeonMapRenderData
import com.mojang.brigadier.StringReader
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.exceptions.CommandSyntaxException
import com.mojang.brigadier.suggestion.Suggestions
import com.mojang.brigadier.suggestion.SuggestionsBuilder
import net.fabricmc.api.ClientModInitializer
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback
import net.fabricmc.fabric.api.client.command.v2.ClientCommands.argument
import net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.network.chat.Component
import org.slf4j.LoggerFactory
import java.awt.image.BufferedImage
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap

/**
 * The loader: Fabric's entrypoint. It registers every hook once (Devonian features, mixin callbacks, the
 * `/dungeonroutes` command) and forwards each one to the current [RoutesModule]. `/dungeonroutes update`
 * replaces that module with the one from a newer jar while the game runs.
 *
 * Keep this package small and stable: any change to it, the mixins or fabric.mod.json needs a restart.
 */
object Boot : ClientModInitializer {
    const val MOD_ID = "dungeonroutes"
    private const val IMPL = "com.github.blazepack.dungeonroutes.RoutesModuleImpl"

    val log = LoggerFactory.getLogger(MOD_ID)!!

    /** Version the game started with (the loader's version). */
    val startVersion: String by lazy {
        FabricLoader.getInstance().getModContainer(MOD_ID).map { it.metadata.version.friendlyString }.orElse("0.0.0")
    }

    /** Version of the module that is running now. */
    @Volatile
    var moduleVersion: String = "0.0.0"
        private set

    @Volatile
    private var module: RoutesModule? = null
    private var childLoader: ModuleClassLoader? = null
    private var featuresAdded = false

    override fun onInitializeClient() {
        ensureModule()
        Updater.init()
        registerCommands()
        ClientPlayConnectionEvents.JOIN.register { _, _, _ -> Updater.onJoin() }
        log.info("Dungeon Routes {} loaded", startVersion)
    }

    /** Called from a mixin right before Devonian initialises its features, so ours show up in /dv. */
    @JvmStatic
    fun preInit() {
        ensureModule()
        if (featuresAdded) return
        featuresAdded = true
        Devonian.addFeatureInstance(RouteGuideFeature)
        Devonian.addFeatureInstance(MapOverlayFeature)
        Devonian.addFeatureInstance(ModCheckFeature)
    }

    @JvmStatic
    fun paintMap(img: BufferedImage?, param: DungeonMapRenderData) {
        call("map paint", Unit) { it.paintMap(img, param) }
    }

    @Synchronized
    private fun ensureModule() {
        if (module != null) return
        // The normal class loader, so dev runs (no jar) work the same way.
        val m = Class.forName(IMPL, true, Boot::class.java.classLoader).getDeclaredConstructor().newInstance() as RoutesModule
        m.start(startVersion)
        moduleVersion = startVersion
        module = m
    }

    // ---- forwarding ----

    private val lastLog = ConcurrentHashMap<String, Long>()

    /** Run [block] on the current module; a bug in the module never crashes the game, it is logged (at most every 10 s). */
    fun <T> call(what: String, fallback: T, block: (RoutesModule) -> T): T {
        val m = module ?: return fallback
        return try {
            block(m)
        } catch (e: VirtualMachineError) {
            throw e
        } catch (e: Throwable) {
            val now = System.currentTimeMillis()
            val last = lastLog[what] ?: 0L
            if (now - last > 10_000) {
                lastLog[what] = now
                log.error("Dungeon Routes: error in {}", what, e)
            }
            fallback
        }
    }

    fun event(source: String, event: Any) = call("$source ${event.javaClass.simpleName}", Unit) { it.onEvent(source, event) }

    // ---- live swap ----

    /**
     * Swap to the module in [jar]. Must run on the client thread. Returns null on success, or why it failed
     * (the old module keeps running then).
     */
    fun swap(jar: Path, version: String): String? {
        val loader = ModuleClassLoader(jar, Boot::class.java.classLoader)
        val next = try {
            val m = Class.forName(IMPL, true, loader).getDeclaredConstructor().newInstance() as RoutesModule
            m.start(version)
            m
        } catch (e: VirtualMachineError) {
            throw e
        } catch (e: Throwable) {
            log.error("Dungeon Routes: new module failed to start", e)
            runCatching { loader.close() }
            return e.toString()
        }
        val old = module
        val state = old?.let { o -> call("export state", emptyMap()) { o.exportState() } } ?: emptyMap()
        old?.let { o -> call("stop old module", Unit) { o.stop() } }
        module = next
        call("import state", Unit) { it.importState(state) }
        childLoader?.let { runCatching { it.close() } }
        childLoader = loader
        moduleVersion = version
        log.info("Dungeon Routes: now running module {}", version)
        return null
    }

    // ---- commands ----

    private fun registerCommands() {
        ClientCommandRegistrationCallback.EVENT.register { dispatcher, _ ->
            dispatcher.register(
                literal(MOD_ID)
                    .executes { forward(it.input, it.source) }
                    // `update` lives here because it outlives the code it replaces.
                    .then(
                        literal("update")
                            .executes { Updater.run(checkOnly = false); 1 }
                            .then(literal("check").executes { Updater.run(checkOnly = true); 1 })
                    )
                    .then(
                        argument("args", StringArgumentType.greedyString())
                            .suggests { ctx, builder -> suggest(builder, ctx.source) }
                            .executes { forward(it.input, it.source) }
                    )
            )
        }
    }

    private fun reader(input: String) = StringReader(input).also { if (it.canRead() && it.peek() == '/') it.skip() }

    private fun forward(input: String, src: FabricClientCommandSource): Int {
        val m = module ?: return 0
        return try {
            m.commands().execute(reader(input), src)
        } catch (e: CommandSyntaxException) {
            src.sendError(Component.literal(e.message ?: "Unknown command"))
            0
        } catch (e: VirtualMachineError) {
            throw e
        } catch (e: Throwable) {
            log.error("Dungeon Routes: command failed", e)
            src.sendError(Component.literal("Dungeon Routes: that command failed ($e)"))
            0
        }
    }

    private fun suggest(builder: SuggestionsBuilder, src: FabricClientCommandSource): CompletableFuture<Suggestions> =
        call("command suggestions", Suggestions.empty()) {
            val inner = it.commands()
            inner.getCompletionSuggestions(inner.parse(reader(builder.input), src), builder.input.length)
        }
}
