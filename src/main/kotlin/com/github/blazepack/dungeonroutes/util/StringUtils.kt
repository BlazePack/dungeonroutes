package com.github.blazepack.dungeonroutes.util

object StringUtils {
    private val removeCodesRegex = "[\\u00a7&][0-9a-fk-or]".toRegex(RegexOption.IGNORE_CASE)
    private val romanValues = mapOf('I' to 1, 'V' to 5, 'X' to 10, 'L' to 50, 'C' to 100, 'D' to 500, 'M' to 1000)
    private val escapedAmp = "&{2}".toRegex()
    private val ampToSection = "&(?=[0-9a-fklmnor])".toRegex()

    fun String.clearCodes(): String = this.replace(removeCodesRegex, "")

    fun String.replaceCodes(): String = this
        .split(escapedAmp)
        .joinToString("&") { it.replace(ampToSection, "§") }

    fun parseRoman(roman: String): Int {
        var lastValue = 0
        var total = 0
        roman.toCharArray().forEach {
            val value = romanValues[it] ?: return@forEach
            if (lastValue < value) total -= lastValue
            else total += lastValue
            lastValue = value
        }
        return total + lastValue
    }

    fun String.camelCaseToSentence(): String =
        replace(Regex("([a-z])([A-Z])"), "$1 $2").replaceFirstChar { it.uppercase() }
}
