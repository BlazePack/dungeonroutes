package com.github.blazepack.dungeonroutes.config

import com.github.blazepack.dungeonroutes.util.BasicState
import com.github.blazepack.dungeonroutes.util.Event
import com.github.blazepack.dungeonroutes.util.EventBus
import com.github.blazepack.dungeonroutes.util.Location
import com.github.blazepack.dungeonroutes.util.State
import com.github.blazepack.dungeonroutes.util.StringUtils.camelCaseToSentence
import com.github.blazepack.dungeonroutes.util.WorldChangeEvent
import net.minecraft.client.Minecraft

/**
 * A toggleable feature with settings, shaped like Devonian's Feature so the copied map code keeps its
 * `addSwitch(...)` / `addDecimalSlider(...)` calls. Listeners added with [on] only run while the feature is
 * enabled and you are in its area.
 */
open class Feature @JvmOverloads constructor(
    val configName: String,
    val description: String = "",
    val category: String = "General",
    val area: String? = null,
    val displayName: String = configName.camelCaseToSentence(),
    val subcategory: String = "General",
    defaultEnabled: Boolean = true,
) {
    val minecraft: Minecraft get() = Minecraft.getInstance()

    val configSwitch = Switch(configName, defaultEnabled, description, displayName, category, subcategory, null)

    protected open fun createRequirements(): List<State<Boolean>?> = listOf(
        area?.let { Location.stateInArea(it.lowercase()) },
    )

    /** Enabled and in the right area. */
    val active: State<Boolean> by lazy {
        createRequirements().filterNotNull().fold(configSwitch.state as State<Boolean>) { a, b -> a.zip(b, Boolean::and) }
    }

    fun isEnabled(): Boolean = active.value

    fun isToggledOn(): Boolean = configSwitch.get()

    init {
        @Suppress("LeakingThis")
        Config.features.add(this)
    }

    private var initialized = false

    fun init() {
        if (initialized) return
        initialized = true
        EventBus.on<WorldChangeEvent> { onWorldChange(it) }
        initialize()
    }

    open fun initialize() {}

    open fun onWorldChange(event: WorldChangeEvent) {}

    inline fun <reified T : Event> on(noinline cb: (T) -> Unit) = EventBus.on(cb).setEnabled(active)

    @JvmOverloads
    fun addSwitch(configName: String, value: Boolean, description: String? = null, displayName: String? = null, subcategory: String = this.subcategory) =
        Switch("${this.configName}$$configName", value, description, displayName ?: configName.camelCaseToSentence(), category, subcategory, configSwitch)

    @JvmOverloads
    fun addDecimalSlider(configName: String, value: Double, min: Double, max: Double, description: String? = null, displayName: String? = null, subcategory: String = this.subcategory) =
        DecimalSlider("${this.configName}$$configName", value, min, max, description, displayName ?: configName.camelCaseToSentence(), category, subcategory, configSwitch)

    @JvmOverloads
    fun addIntSlider(configName: String, value: Int, min: Int, max: Int, description: String? = null, displayName: String? = null, subcategory: String = this.subcategory) =
        IntSlider("${this.configName}$$configName", value, min, max, description, displayName ?: configName.camelCaseToSentence(), category, subcategory, configSwitch)

    @JvmOverloads
    fun addSelection(configName: String, value: Int, options: List<String>, description: String? = null, displayName: String? = null, subcategory: String = this.subcategory) =
        Selection("${this.configName}$$configName", value, options, description, displayName ?: configName.camelCaseToSentence(), category, subcategory, configSwitch)

    @JvmOverloads
    fun addColorPicker(configName: String, value: Int, description: String? = null, displayName: String? = null, subcategory: String = this.subcategory) =
        ColorPicker("${this.configName}$$configName", value, description, displayName ?: configName.camelCaseToSentence(), category, subcategory, configSwitch)

    @JvmOverloads
    fun addTextInput(configName: String, value: String = "", description: String? = null, displayName: String? = null, subcategory: String = this.subcategory) =
        TextInput("${this.configName}$$configName", value, description, displayName ?: configName.camelCaseToSentence(), category, subcategory, configSwitch)

    @JvmOverloads
    fun addButton(onClick: () -> Unit, buttonTitle: String = "Click!", description: String? = null, displayName: String? = null, subcategory: String = this.subcategory) =
        Button(onClick, buttonTitle, description, displayName, category, subcategory, configSwitch)
}

/** Shorthand for a state that is always [v]. */
fun constState(v: Boolean): State<Boolean> = BasicState(v)
