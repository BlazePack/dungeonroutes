package com.github.blazepack.dungeonroutes.boot

import java.net.URL
import java.net.URLClassLoader
import java.nio.file.Path

/**
 * Loads the module classes of a newer jar while the game runs.
 *
 * Child-first for the mod's own classes except the loader (`.boot.`) and the mixins (`.mixin.`), which must
 * stay the ones the game started with. Everything else (Minecraft, Fabric, Devonian, Kotlin, Gson) and the
 * shared [RoutesModule] interface come from the parent.
 */
class ModuleClassLoader(jar: Path, parent: ClassLoader) :
    URLClassLoader("dungeonroutes-module", arrayOf(jar.toUri().toURL()), parent) {

    private fun isModuleClass(name: String) =
        name.startsWith(PKG) && !name.startsWith("$PKG.boot.") && !name.startsWith("$PKG.mixin.")

    override fun loadClass(name: String, resolve: Boolean): Class<*> {
        if (!isModuleClass(name)) return super.loadClass(name, resolve)
        synchronized(getClassLoadingLock(name)) {
            val c = findLoadedClass(name) ?: try {
                findClass(name)
            } catch (_: ClassNotFoundException) {
                parent.loadClass(name)
            }
            if (resolve) resolveClass(c)
            return c
        }
    }

    // Bundled data files come from the new jar too.
    override fun getResource(name: String): URL? = findResource(name) ?: parent.getResource(name)

    companion object {
        private const val PKG = "com.github.blazepack.dungeonroutes"
    }
}
