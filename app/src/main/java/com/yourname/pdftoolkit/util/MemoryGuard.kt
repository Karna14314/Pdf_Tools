package com.yourname.pdftoolkit.util

import java.io.IOException

class LowMemoryException(
    message: String = "Not enough memory to process the file. Try with a smaller PDF or close other apps.",
    cause: Throwable? = null
) : IOException(message, cause)

object MemoryGuard {
    private const val MIN_FREE_MB = 40L

    internal var freeMemoryMbProvider: () -> Long = ::computeFreeMemoryMb

    fun checkMemory(operationName: String) {
        val freeMb = freeMemoryMbProvider()
        if (freeMb < MIN_FREE_MB) {
            throw LowMemoryException(
                "Not enough memory for $operationName (${freeMb}MB available). Try with a smaller PDF or close other apps."
            )
        }
    }

    fun freeMemoryMb(): Long = freeMemoryMbProvider()

    private fun computeFreeMemoryMb(): Long {
        val rt = Runtime.getRuntime()
        return (rt.maxMemory() - rt.totalMemory() + rt.freeMemory()) / (1024 * 1024)
    }
}
