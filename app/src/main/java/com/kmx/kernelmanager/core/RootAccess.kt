package com.kmx.kernelmanager.core

import com.topjohnwu.superuser.Shell

/** Root is detected by effective UID, not by assuming a particular root manager. */
object RootAccess {
    fun check(): Pair<Boolean, String> {
        return try {
            val result = Shell.cmd("id").exec()
            val output = (result.out + result.err).joinToString(" ").trim()
            val granted = result.isSuccess && Regex("\\buid=0(?:\\(|\\b)").containsMatchIn(output)
            if (granted) true to "Root shell active (uid=0)"
            else false to "Root permission not granted: ${output.take(120)}"
        } catch (t: Throwable) {
            false to "Root unavailable: ${t.message ?: "unknown error"}"
        }
    }
}
