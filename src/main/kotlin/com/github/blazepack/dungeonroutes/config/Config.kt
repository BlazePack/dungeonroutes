package com.github.blazepack.dungeonroutes.config

import com.github.blazepack.dungeonroutes.util.BasicState
import com.google.gson.GsonBuilder
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import net.fabricmc.loader.api.FabricLoader
import org.slf4j.LoggerFactory
import java.awt.Color
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/**
 * All settings, saved to `config/dungeonroutes.json`. Settings register themselves here; the settings
 * screen lists them by category and subcategory in the order they were made.
 */
object Config {
    private val log = LoggerFactory.getLogger("dungeonroutes")
    private val gson = GsonBuilder().setPrettyPrinting().create()
    /** For tests. */
    internal var fileOverride: Path? = null
    private val file: Path get() = fileOverride ?: FabricLoader.getInstance().configDir.resolve("dungeonroutes.json")

    private var data = JsonObject()
    private var loaded = false
    @Volatile
    private var dirty = false

    val settings = mutableListOf<Setting<*>>()
    val categories = linkedMapOf<String, MutableList<Setting<*>>>()
    val features = mutableListOf<Feature>()

    /**
     * Saved before v0.4.1, when every slider was loaded too early (before its min/max were set) and saved back
     * as 0. Slider values from such a file are ignored, so everyone gets the defaults back.
     */
    private const val VERSION = 2
    internal var ignoreSavedSliders = false
        private set

    /** Adds a setting to the lists. Its saved value is loaded by [loadIfReady] once the setting is fully built. */
    fun register(s: Setting<*>) {
        settings.add(s)
        categories.getOrPut(s.category) { mutableListOf() }.add(s)
    }

    /** Called at the end of each setting class's constructor, after all its fields (min, max, options) are set. */
    fun loadIfReady(s: Setting<*>) {
        if (loaded) s.load(data)
    }

    fun load() {
        data = try {
            if (Files.exists(file)) JsonParser.parseString(Files.readString(file)).asJsonObject else JsonObject()
        } catch (e: Exception) {
            log.warn("Dungeon Routes: can't read {}, using defaults", file, e)
            JsonObject()
        }
        val version = data.get("configVersion")?.takeIf { it.isJsonPrimitive }?.asInt ?: 1
        ignoreSavedSliders = version < VERSION
        if (version != VERSION) {
            data.addProperty("configVersion", VERSION)
            markDirty()
        }
        loaded = true
        settings.forEach { it.load(data) }
    }

    fun raw(key: String): JsonElement? = data.get(key)

    fun putRaw(key: String, value: JsonElement) {
        data.add(key, value)
        markDirty()
    }

    fun markDirty() {
        dirty = true
    }

    /** Called every tick; writes at most once per tick. */
    fun saveIfDirty() {
        if (!dirty) return
        dirty = false
        save()
    }

    fun save() {
        settings.forEach { it.store(data) }
        try {
            Files.createDirectories(file.parent)
            val tmp = file.resolveSibling("dungeonroutes.json.tmp")
            Files.writeString(tmp, gson.toJson(data))
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (e: Exception) {
            log.warn("Dungeon Routes: can't save {}", file, e)
        }
    }
}

abstract class Setting<T>(
    val key: String,
    val default: T,
    description: String?,
    displayName: String?,
    val category: String,
    val subcategory: String,
    val parent: Setting<Boolean>?,
) {
    val description = description ?: ""
    val displayName = displayName ?: key.substringAfterLast('$')
    val state = BasicState(default)

    open fun get(): T = state.value

    open fun set(newVal: T) {
        if (state.value == newVal) return
        state.value = newVal
        Config.markDirty()
    }

    fun reset() = set(default)

    fun onChange(cb: (T) -> Unit) = apply { state.listen(cb) }

    protected abstract fun read(e: JsonElement): T?
    protected abstract fun write(v: T): JsonElement?

    fun load(o: JsonObject) {
        val e = o.get(key) ?: return
        val v = try { read(e) } catch (_: Exception) { null } ?: return
        state.value = v
    }

    fun store(o: JsonObject) {
        val e = write(get()) ?: return
        o.add(key, e)
    }

    init {
        // Only lists it: the subclass's own fields aren't set yet, so loading here would read min/max/options
        // as 0/null. Each subclass calls Config.loadIfReady(this) from its own init block instead.
        @Suppress("LeakingThis")
        Config.register(this)
    }
}

class Switch(key: String, default: Boolean, description: String?, displayName: String?, category: String, subcategory: String, parent: Setting<Boolean>?) :
    Setting<Boolean>(key, default, description, displayName, category, subcategory, parent) {
    init { Config.loadIfReady(this) }
    override fun read(e: JsonElement) = e.asBoolean
    override fun write(v: Boolean) = JsonPrimitive(v)
    fun toggle() = set(!get())
}

class DecimalSlider(
    key: String, default: Double, val min: Double, val max: Double,
    description: String?, displayName: String?, category: String, subcategory: String, parent: Setting<Boolean>?,
) : Setting<Double>(key, default, description, displayName, category, subcategory, parent) {
    init { Config.loadIfReady(this) }
    override fun read(e: JsonElement) = if (Config.ignoreSavedSliders) null else e.asDouble.coerceIn(min, max)
    override fun write(v: Double) = JsonPrimitive(v)
}

class IntSlider(
    key: String, default: Int, val min: Int, val max: Int,
    description: String?, displayName: String?, category: String, subcategory: String, parent: Setting<Boolean>?,
) : Setting<Int>(key, default, description, displayName, category, subcategory, parent) {
    init { Config.loadIfReady(this) }
    override fun read(e: JsonElement) = if (Config.ignoreSavedSliders) null else e.asInt.coerceIn(min, max)
    override fun write(v: Int) = JsonPrimitive(v)
}

class Selection(
    key: String, default: Int, val options: List<String>,
    description: String?, displayName: String?, category: String, subcategory: String, parent: Setting<Boolean>?,
) : Setting<Int>(key, default, description, displayName, category, subcategory, parent) {
    init { Config.loadIfReady(this) }
    override fun read(e: JsonElement) = e.asInt.takeIf { it in options.indices }
    override fun write(v: Int) = JsonPrimitive(v)
    fun getCurrent(): String = options.getOrElse(get()) { options[0] }
}

class ColorPicker(key: String, default: Int, description: String?, displayName: String?, category: String, subcategory: String, parent: Setting<Boolean>?) :
    Setting<Int>(key, default, description, displayName, category, subcategory, parent) {
    init { Config.loadIfReady(this) }
    private var color = Color(default, true)
    override fun read(e: JsonElement) = e.asInt
    override fun write(v: Int) = JsonPrimitive(v)
    fun getColor(): Color {
        if (color.rgb != get()) color = Color(get(), true)
        return color
    }
}

class TextInput(key: String, default: String, description: String?, displayName: String?, category: String, subcategory: String, parent: Setting<Boolean>?) :
    Setting<String>(key, default, description, displayName, category, subcategory, parent) {
    init { Config.loadIfReady(this) }
    override fun read(e: JsonElement): String = e.asString
    override fun write(v: String) = JsonPrimitive(v)
}

/** A button in the settings screen; not saved. */
class Button(
    val onClick: () -> Unit, val buttonTitle: String,
    description: String?, displayName: String?, category: String, subcategory: String, parent: Setting<Boolean>?,
) : Setting<Unit>("button\$" + (displayName ?: buttonTitle), Unit, description, displayName ?: buttonTitle, category, subcategory, parent) {
    init { Config.loadIfReady(this) }
    override fun read(e: JsonElement): Unit? = null
    override fun write(v: Unit): JsonElement? = null
}

/** "Move" button in the settings screen that opens the HUD editor. */
class EditHudButton(val hud: HudFeature, category: String, subcategory: String, parent: Setting<Boolean>?) :
    Setting<Unit>("edithud\$" + hud.configName, Unit, "Drag to move, scroll to resize.", "Move / Resize", category, subcategory, parent) {
    init { Config.loadIfReady(this) }
    override fun read(e: JsonElement): Unit? = null
    override fun write(v: Unit): JsonElement? = null
}
