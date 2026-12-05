package moe.hx030.momogram.utils

import android.os.Build
import android.os.Process
import okhttp3.internal.closeQuietly
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLog
import java.io.File
import java.io.InputStream
import java.util.zip.ZipFile

object FileUtil {

    @JvmStatic
    fun deleteDirectory(directoryToBeDeleted: File): Boolean {
        val allContents = directoryToBeDeleted.listFiles()
        if (allContents != null) {
            for (file in allContents) {
                deleteDirectory(file)
            }
        }
        return directoryToBeDeleted.delete()
    }

    @JvmStatic
    fun initDir(dir: File) {

        var parentDir: File? = dir

        while (parentDir != null) {

            if (parentDir.isDirectory) break

            if (parentDir.isFile) parentDir.deleteRecursively()

            parentDir = parentDir.parentFile

        }

        dir.mkdirs()

        // ignored

    }

    @JvmStatic
    @JvmOverloads
    fun delete(file: File?, filter: (File) -> Boolean = { true }) {

        runCatching {

            file?.takeIf { filter(it) }?.deleteRecursively()

        }

    }

    @JvmStatic
    fun initFile(file: File) {

        file.parentFile?.also { initDir(it) }

        if (!file.isFile) {

            if (file.isDirectory) file.deleteRecursively()

            if (!file.isFile) {

                if (!file.createNewFile() && !file.isFile) {

                    error("unable to create file ${file.path}")

                }

            }

        }

    }

    @JvmStatic
    fun readUtf8String(file: File) = file.readText()

    @JvmStatic
    fun writeUtf8String(text: String, save: File) {

        initFile(save)

        save.writeText(text)

    }

    @JvmStatic
    fun saveAsset(path: String, saveTo: File) {

        val assets = ApplicationLoader.applicationContext.assets

        saveTo.outputStream().use {

            IoUtil.copy(assets.open(path), it)

        }

    }

    @JvmStatic
    @Suppress("DEPRECATION") val abi by lazy {

        val libDirs = mutableListOf<String>()

        ZipFile(ApplicationLoader.applicationContext.applicationInfo.sourceDir).also {

            it.getEntry("lib/") ?: return@also

            for (entry in it.entries()) {

                if (entry.isDirectory && it.name.length > 4 && it.name.startsWith("lib/")) {

                    libDirs.add(entry.name.substringAfter("lib/").substringBefore("/"))

                }

            }

            it.closeQuietly()

        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {

            ApplicationLoader.applicationContext.applicationInfo.splitSourceDirs?.forEach { split ->

                ZipFile(split).use {

                    it.getEntry("lib/") ?: return@use

                    for (entry in it.entries()) {

                        if (entry.isDirectory && it.name.length > 4 && it.name.startsWith("lib/")) {

                            libDirs.add(entry.name.substringAfter("lib/").substringBefore("/"))

                        }

                    }

                    it.closeQuietly()

                }

            }

        }

        if (libDirs.size == 1) libDirs[0] else {

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                Build.SUPPORTED_ABIS[0]
            } else {
                Build.CPU_ABI
            }.lowercase()

        }.also {

            FileLog.d("current abi: $it")

        }

    }

    @JvmStatic
    fun findLibInApk(name: String): String? {

        val appInfo = ApplicationLoader.applicationContext.applicationInfo

        val apks = mutableListOf<String>()

        appInfo.sourceDir?.let { apks.add(it) }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {

            appInfo.splitSourceDirs?.let { apks.addAll(it) }

        }

        val abis = mutableListOf<String>()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {

            abis.addAll(Build.SUPPORTED_ABIS)

        } else {

            abis.add(Build.CPU_ABI)

            abis.add(Build.CPU_ABI2)

        }

        abis.removeAll { it.isEmpty() }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {

            val is64BitProcess = Process.is64Bit()

            abis.sortBy { if (it.contains("64") == is64BitProcess) 0 else 1 }

        }

        for (apk in apks) {

            try {

                ZipFile(apk).use { zip ->

                    for (abi in abis.distinct()) {

                        val entry = "lib/$abi/$name"

                        if (zip.getEntry(entry) != null) {

                            FileLog.d("lib found in apk: $apk!/$entry")

                            return "$apk!/$entry"

                        }

                    }

                }

            } catch (e: Throwable) {

                FileLog.e("failed to open $apk", e)

            }

        }

        return null

    }

    @JvmStatic
    fun extLib(name: String): File {

        val soName = "lib$name.so"

        val newFile = File(ApplicationLoader.getDataDirFixed(), "cache/lib/$soName")

        newFile.parentFile?.mkdirs()

        delete(newFile)

        val abis = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            Build.SUPPORTED_ABIS.toList()
        } else {
            listOf(Build.CPU_ABI, Build.CPU_ABI2).filter { it.isNotEmpty() }
        }

        val failures = mutableListOf<String>()

        for (abi in abis) {

            val tmpFile = File(newFile.parentFile, "${newFile.name}.$abi.tmp")

            try {

                saveNonAsset("lib/$abi/$soName", tmpFile)

                delete(newFile)

                if (!tmpFile.renameTo(newFile)) {

                    tmpFile.copyTo(newFile, overwrite = true)

                    tmpFile.delete()

                }

                if (!newFile.canExecute()) {

                    newFile.setExecutable(true)

                }

                FileLog.d("lib extracted with abi ($abi): $newFile")

                return newFile

            } catch (e: Throwable) {

                tmpFile.delete()

                delete(newFile)

                val reason = "$abi: ${e.message ?: e.javaClass.simpleName}"

                FileLog.d(reason)

                failures.add(reason)

            }

        }

        error("library not found $soName (${failures.joinToString(", ")})")

    }


    @JvmStatic
    fun saveNonAsset(path: String, saveTo: File) {

        runCatching {

            IoUtil.getResourceObj(path).stream.use {

                FileLog.d("found nonAsset in resources: $path")

                IoUtil.copy(it, saveTo)

                return

            }

        }

        ZipFile(ApplicationLoader.applicationContext.applicationInfo.sourceDir).use {

            it.getInputStream(it.getEntry(path) ?: return@use).use { ins ->

                FileLog.d("found nonAsset in main apk: $path")

                IoUtil.copy(ins, saveTo)

                return

            }

        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {

            ApplicationLoader.applicationContext.applicationInfo.splitSourceDirs?.forEach { split ->

                ZipFile(split).use {

                    it.getInputStream(it.getEntry(path) ?: return@use).use { ins ->

                        FileLog.d("found nonAsset in split apk: $path, $split")

                        IoUtil.copy(ins, saveTo)

                        return

                    }

                }

            }

        }

        error("res not found: $path")

    }

}