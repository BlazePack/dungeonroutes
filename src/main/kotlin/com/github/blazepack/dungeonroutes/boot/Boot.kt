package com.github.blazepack.dungeonroutes.boot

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
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.network.protocol.Packet
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.network.chat.Component
import org.slf4j.LoggerFactory
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap

/**
 * The loader: Fabric's entrypoint. It registers every hook once (Fabric events, mixin callbacks, the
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

    override fun onInitializeClient() {
        ensureModule()
        Updater.init()
        registerCommands()
        ClientPlayConnectionEvents.JOIN.register { _, _, _ -> Updater.onJoin() }
        ClientTickEvents.END_CLIENT_TICK.register { call("tick", Unit) { m -> m.onTick() } }
        ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register { _, _ -> call("world change", Unit) { m -> m.onWorldChange() } }
        ClientReceiveMessageEvents.ALLOW_GAME.register { message, overlay ->
            call("chat", Unit) { m -> m.onChat(message, overlay) }
            true
        }
        log.info("Dungeon Routes {} loaded", startVersion)
    }

    /** From the HUD mixin. */
    @JvmStatic
    fun renderHud(ctx: GuiGraphicsExtractor) {
        call("hud render", Unit) { it.onRenderHud(ctx) }
    }

    /** From the connection mixin, on the network thread. */
    @JvmStatic
    fun packet(packet: Packet<*>) {
        call("packet", Unit) { it.onPacket(packet) }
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
