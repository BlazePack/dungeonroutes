package com.github.blazepack.dungeonroutes.boot

import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.client.Minecraft
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.DigestInputStream
import java.security.MessageDigest
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.io.path.exists
import kotlin.io.path.isRegularFile
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name

/** `config/dungeonroutes-update.json`. Reread on every command, so edits apply without a restart. */
data class UpdateConfig(val repo: String, val githubToken: String, val checkOnJoin: Boolean) {
    companion object {
        private const val DEFAULT_REPO = "BlazePack/dungeonroutes"
        private val file: Path get() = FabricLoader.getInstance().configDir.resolve("dungeonroutes-update.json")

        fun load(): UpdateConfig {
            val o = try {
                if (file.exists()) JsonParser.parseString(Files.readString(file)).asJsonObject else JsonObject()
            } catch (e: Exception) {
                Boot.log.warn("Dungeon Routes: can't read {}, using defaults", file, e)
                JsonObject()
            }
            fun str(k: String) = o.get(k)?.takeIf { it.isJsonPrimitive }?.asString
            val cfg = UpdateConfig(
                repo = str("repo")?.trim()?.takeIf { it.contains('/') } ?: DEFAULT_REPO,
                githubToken = str("githubToken")?.trim() ?: "",
                checkOnJoin = o.get("checkOnJoin")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: true,
            )
            // Write any missing keys with their defaults, so the file shows what can be set.
            if (!o.has("repo") || !o.has("githubToken") || !o.has("checkOnJoin")) {
                val out = JsonObject().apply {
                    addProperty("repo", cfg.repo)
                    addProperty("githubToken", cfg.githubToken)
                    addProperty("checkOnJoin", cfg.checkOnJoin)
                }
                runCatching {
                    Files.createDirectories(file.parent)
                    Files.writeString(file, GsonBuilder().setPrettyPrinting().create().toJson(out))
                }
            }
            return cfg
        }
    }
}

class UpdateException(message: String) : Exception(message)

/**
 * Downloads the newest GitHub release and applies it: live when only the module changed, otherwise (and in
 * any case, for the next launch) by replacing the jar in mods/ after the game closes.
 *
 * This is loader code: changes here take effect after a restart.
 */
object Updater {
    private const val API = "https://api.github.com"
    private val busy = AtomicBoolean()
    private var checkedOnJoin = false

    private val updatesDir: Path by lazy { FabricLoader.getInstance().gameDir.resolve("dungeonroutes").resolve("updates") }
    private val helperDir: Path get() = updatesDir.resolve("helper")

    /** The jar the game loaded us from; null in a dev run. */
    private val runningJar: Path? by lazy {
        FabricLoader.getInstance().getModContainer(Boot.MOD_ID).orElse(null)?.origin
            ?.let { runCatching { it.paths }.getOrNull() }
            ?.firstOrNull { it.isRegularFile() && it.name.endsWith(".jar") }
    }

    @Volatile
    private var staged: Path? = null
    @Volatile
    private var stagedVersion: String? = null
    private var hookInstalled = false

    private val http: HttpClient by lazy {
        HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(15))
            .build()
    }

    fun init() {
        // Leftovers from an earlier session (installed or abandoned downloads).
        runCatching {
            if (updatesDir.exists()) {
                updatesDir.listDirectoryEntries()
                    .filter { it.isRegularFile() && (it.name.endsWith(".jar") || it.name.endsWith(".part")) }
                    .forEach { Files.deleteIfExists(it) }
            }
        }
        runCatching { UpdateConfig.load() }
    }

    private fun chat(msg: String) {
        val text = net.minecraft.network.chat.Component.literal("&b[Dungeon Routes] &r$msg".replace(Regex("&(?=[0-9a-fk-or])"), "§"))
        Minecraft.getInstance().execute { Minecraft.getInstance().player?.sendSystemMessage(text) }
    }

    private fun background(name: String, block: () -> Unit) {
        Thread.ofVirtual().name("dungeonroutes-$name").start {
            try {
                block()
            } catch (e: UpdateException) {
                chat("&c${e.message}")
            } catch (e: Exception) {
                Boot.log.error("Dungeon Routes: update failed", e)
                chat("&cUpdate failed: $e")
            } finally {
                busy.set(false)
            }
        }
    }

    /** Once per launch, on the first world join: say when a newer version is out. */
    fun onJoin() {
        if (checkedOnJoin) return
        checkedOnJoin = true
        val cfg = runCatching { UpdateConfig.load() }.getOrNull() ?: return
        if (!cfg.checkOnJoin || !busy.compareAndSet(false, true)) return
        Thread.ofVirtual().name("dungeonroutes-joincheck").start {
            try {
                Thread.sleep(3000)
                val rel = fetchLatest(cfg)
                if (Releases.isNewer(rel.version, newestKnown())) {
                    chat("&ev${rel.version} is out (you have v${Boot.moduleVersion}). Run &f/dungeonroutes update")
                }
            } catch (e: Exception) {
                Boot.log.info("Dungeon Routes: update check failed: {}", e.message)
            } finally {
                busy.set(false)
            }
        }
    }

    /** The running module's version, or the downloaded one waiting for a restart if that is newer. */
    private fun newestKnown(): String {
        val s = stagedVersion
        return if (s != null && Releases.isNewer(s, Boot.moduleVersion)) s else Boot.moduleVersion
    }

    fun run(checkOnly: Boolean) {
        if (!busy.compareAndSet(false, true)) {
            chat("&7An update check is already running.")
            return
        }
        background("update") { update(checkOnly) }
    }

    private fun update(checkOnly: Boolean) {
        val cfg = UpdateConfig.load()
        chat("&7Checking github.com/${cfg.repo} for updates…")
        val rel = fetchLatest(cfg)
        val current = Boot.moduleVersion

        if (!Releases.isNewer(rel.version, current)) {
            chat("&aYou're up to date (v$current, latest release v${rel.version}).")
            return
        }
        val waiting = stagedVersion
        if (waiting != null && !Releases.isNewer(rel.version, waiting)) {
            chat("&ev$waiting is already downloaded and installs when you close the game. Restart to use it.")
            return
        }
        if (checkOnly) {
            chat("&ev${rel.version} is out (you have v$current). Run &f/dungeonroutes update")
            return
        }

        val mc = FabricLoader.getInstance().getModContainer("minecraft").map { it.metadata.version.friendlyString }.orElse("")
        val asset = Releases.pickAsset(rel.assets, mc)
            ?: throw UpdateException("Release ${rel.tag} has no jar for Minecraft $mc. Get it from ${rel.htmlUrl}")
        chat("&7Downloading ${asset.name}…")
        val jar = download(asset, cfg)

        val running = runningJar
        val changes = if (running != null) ShellCheck.loaderChanges(running, jar) else emptyList()
        if (changes.isNotEmpty()) {
            Boot.log.info("Dungeon Routes: v{} changes loader files {}, can't apply live", rel.version, changes)
            stage(jar, rel.version)
            chat("&ev${rel.version} changes the part of the mod that can't be swapped while the game runs. It installs when you close the game; restart to use it.")
            return
        }

        val err = onClientThread { Boot.swap(jar, rel.version) }
        if (err != null) {
            if (running != null) {
                stage(jar, rel.version)
                chat("&cCouldn't apply v${rel.version} live ($err). It installs when you close the game; restart to use it.")
            } else {
                chat("&cCouldn't apply v${rel.version} live ($err).")
            }
            return
        }
        if (running != null) {
            stage(jar, rel.version)
            chat("&aUpdated to v${rel.version} live. The jar in mods/ is replaced when you close the game.")
        } else {
            chat("&aUpdated to v${rel.version} live (dev run: mods folder left alone).")
        }
    }

    private fun <T> onClientThread(block: () -> T): T {
        val f = CompletableFuture<T>()
        Minecraft.getInstance().execute {
            try {
                f.complete(block())
            } catch (e: Throwable) {
                f.completeExceptionally(e)
            }
        }
        return f.join()
    }

    // ---- GitHub ----

    private fun request(url: String, cfg: UpdateConfig, accept: String): HttpRequest.Builder {
        val b = HttpRequest.newBuilder(URI.create(url))
            .timeout(Duration.ofSeconds(60))
            .header("User-Agent", "dungeonroutes-updater")
            .header("Accept", accept)
        // Only GitHub's API gets the token; the signed download URL it redirects to rejects it.
        if (cfg.githubToken.isNotEmpty() && URI.create(url).host.equals("api.github.com", ignoreCase = true)) {
            b.header("Authorization", "Bearer ${cfg.githubToken}")
        }
        return b
    }

    private fun fetchLatest(cfg: UpdateConfig): Release {
        val res = http.send(
            request("$API/repos/${cfg.repo}/releases/latest", cfg, "application/vnd.github+json").GET().build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        when (res.statusCode()) {
            200 -> return Releases.parse(res.body())
            404 -> throw UpdateException(
                if (cfg.githubToken.isEmpty()) "No published release found for github.com/${cfg.repo}. If the repo is private, put a GitHub token in config/dungeonroutes-update.json (githubToken)."
                else "No published release found for github.com/${cfg.repo} (or the token can't see that repo)."
            )
            401 -> throw UpdateException("GitHub rejected the token in config/dungeonroutes-update.json.")
            403, 429 -> throw UpdateException("GitHub refused the request (rate limit?). Try again later.")
            else -> throw UpdateException("GitHub answered ${res.statusCode()} for the latest release.")
        }
    }

    private fun download(asset: ReleaseAsset, cfg: UpdateConfig): Path {
        Files.createDirectories(updatesDir)
        val target = updatesDir.resolve(asset.name)
        val part = updatesDir.resolve(asset.name + ".part")
        var url = asset.apiUrl.ifEmpty { asset.downloadUrl }
        var hops = 0
        while (true) {
            val res = http.send(
                request(url, cfg, "application/octet-stream").GET().build(),
                HttpResponse.BodyHandlers.ofInputStream(),
            )
            val code = res.statusCode()
            if (code in 300..399) {
                res.body().close()
                val loc = res.headers().firstValue("location").orElseThrow { UpdateException("Download redirect without a location") }
                if (++hops > 5) throw UpdateException("Too many redirects downloading ${asset.name}")
                url = URI.create(url).resolve(loc).toString()
                continue
            }
            if (code != 200) {
                res.body().close()
                throw UpdateException("Download of ${asset.name} failed (HTTP $code).")
            }
            val md = MessageDigest.getInstance("SHA-256")
            DigestInputStream(res.body(), md).use { input ->
                Files.newOutputStream(part).use { out -> input.copyTo(out) }
            }
            val size = Files.size(part)
            val hex = md.digest().joinToString("") { "%02x".format(it) }
            if (asset.size >= 0 && size != asset.size) {
                Files.deleteIfExists(part)
                throw UpdateException("Download of ${asset.name} is incomplete ($size of ${asset.size} bytes). Try again.")
            }
            if (asset.sha256 != null && hex != asset.sha256) {
                Files.deleteIfExists(part)
                throw UpdateException("Download of ${asset.name} doesn't match GitHub's checksum. Try again.")
            }
            try {
                Files.move(part, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: Exception) {
                Files.move(part, target, StandardCopyOption.REPLACE_EXISTING)
            }
            return target
        }
    }

    // ---- install on exit ----

    @Synchronized
    private fun stage(jar: Path, version: String) {
        if (runningJar == null) return
        staged = jar
        stagedVersion = version
        if (hookInstalled) return
        val cls = UpdateHelper::class.java.name.replace('.', '/') + ".class"
        val dest = helperDir.resolve(cls)
        Files.createDirectories(dest.parent)
        val bytes = Boot::class.java.classLoader.getResourceAsStream(cls)?.use { it.readBytes() }
            ?: throw UpdateException("Can't find the update installer inside the mod jar.")
        Files.write(dest, bytes)
        Runtime.getRuntime().addShutdownHook(Thread({ launchHelper() }, "dungeonroutes-install"))
        hookInstalled = true
    }

    private fun launchHelper() {
        val newJar = staged ?: return
        val oldJar = runningJar ?: return
        try {
            val java = ProcessHandle.current().info().command().orElse(null)
                ?: File(System.getProperty("java.home"), "bin/java").path
            ProcessBuilder(
                java, "-cp", helperDir.toString(), UpdateHelper::class.java.name,
                ProcessHandle.current().pid().toString(), oldJar.toString(), newJar.toString(),
            )
                .redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.appendTo(updatesDir.resolve("install.log").toFile()))
                .start()
        } catch (e: Exception) {
            System.err.println("Dungeon Routes: couldn't start the update installer: $e")
        }
    }
}
