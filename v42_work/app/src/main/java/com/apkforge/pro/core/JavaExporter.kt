package com.apkforge.pro.core

import jadx.api.JadxArgs
import jadx.api.JadxDecompiler
import jadx.api.impl.NoOpCodeCache
import java.io.File

/** APK/DEX to Java source using jadx. The result is a reconstruction, not the original source. */
object JavaExporter {

    data class Result(val javaFiles: Int, val errors: Int)

    fun export(input: File, outDir: File): Result {
        require(input.isFile) { "No input file" }
        outDir.mkdirs()
        val args = JadxArgs()
        args.setInputFile(input)
        args.setOutDir(outDir)
        args.setThreadsCount(2) // keeps memory use low on phones
        args.setCodeCache(NoOpCodeCache())
        val errors = JadxDecompiler(args).use { jadx ->
            jadx.load()
            jadx.save()
            jadx.errorsCount
        }
        val files = outDir.walkTopDown().count { it.isFile && it.extension == "java" }
        check(files > 0) { "jadx produced no Java files ($errors errors)" }
        return Result(files, errors)
    }
}
