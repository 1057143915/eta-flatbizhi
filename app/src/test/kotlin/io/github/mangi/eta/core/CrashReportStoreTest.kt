package io.github.mangi.eta.core

import android.app.ApplicationExitInfo
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashReportStoreTest {

    @Test
    fun sanitizeRedactsTokensCookiesAndKeys() {
        val raw = "Failed request Authorization: Bearer abcdef.123456 key=sk-secret123456789 Cookie: PHPSESSID=xyz123"
        val clean = CrashReportStore.sanitizeSensitiveText(raw)
        assertFalse(clean.contains("abcdef.123456"))
        assertFalse(clean.contains("sk-secret123456789"))
        assertFalse(clean.contains("PHPSESSID=xyz123"))
        assertTrue(clean.contains("[REDACTED"))
    }

    @Test
    fun breadcrumbsRespectRingBufferCapacity() {
        repeat(160) { index ->
            CrashReportStore.recordBreadcrumb("W", "event-$index")
        }
        val snapshot = CrashReportStore.snapshotBreadcrumbs()
        assertEquals(150, snapshot.size)
        assertTrue(snapshot.last().contains("event-159"))
        assertFalse(snapshot.first().contains("event-0]"))
    }

    @Test
    fun diagnosticBundlePlacesCrashReportBeforeBreadcrumbs() {
        val bundle = CrashReportStore.formatDiagnosticBundle(
            envHeader = "App: Eta Flat 4.2.0-coexist\n",
            breadcrumbs = listOf("2026-12-08 12:00:00.000 [NAV] route=home"),
            latestCrash = "Exception: java.lang.IllegalStateException: boom",
            latestCrashPath = "/storage/emulated/0/Android/data/io.github.mangi.eta.coexist/files/crash_reports/crash_1.txt",
        )
        val crashIndex = bundle.indexOf("=== Latest Crash Report ===")
        val breadcrumbsIndex = bundle.indexOf("--- Breadcrumbs (1) ---")
        assertTrue(crashIndex in 0 until breadcrumbsIndex)
        assertTrue(bundle.contains("LogPath: /storage/emulated/0/Android/data/"))
    }

    @Test
    fun formatExitTraceDecodesNativeTombstoneProtoIntoReadableStack() {
        val frame0 = proto {
            varint(1, 0x1234L) // rel_pc
            string(4, "eta_crash_fn") // function_name
            varint(5, 0x20L) // function_offset
            string(6, "/data/app/libeta_quickjs.so") // file_name
        }
        val frame1 = proto {
            varint(1, 0x5678L)
            string(4, "caller_fn")
            string(6, "/apex/com.android.art/lib64/libart.so")
        }
        val thread = proto {
            varint(1, 4242L) // id
            string(2, "RenderThread") // name
            bytes(4, frame0) // current_backtrace
            bytes(4, frame1)
        }
        val threadEntry = proto {
            varint(1, 4242L)
            bytes(2, thread)
        }
        val signal = proto {
            varint(1, 11L) // number (SIGSEGV)
            string(2, "SIGSEGV") // name
            varint(3, 1L) // code
            string(4, "SEGV_MAPERR") // code_name
            varint(8, 1L) // has_fault_address
            varint(9, 0xDEAD_BEEFL) // fault_address
        }
        val cause = proto {
            string(1, "null pointer dereference")
        }
        val tombstone = proto {
            string(2, "OPPO/PKT110/OP5DCBL1:17/CP2A") // build_fingerprint
            string(4, "2026-12-27 17:24:36+0800") // timestamp
            varint(5, 1001L) // pid
            varint(6, 4242L) // tid
            bytes(10, signal) // signal_info
            string(14, "Check failed: token=secret123") // abort_message
            bytes(15, cause) // causes
            bytes(16, threadEntry) // threads
        }

        val formatted = CrashReportStore.formatExitTrace(ApplicationExitInfo.REASON_CRASH_NATIVE, tombstone)
        assertTrue(formatted.contains("SIGSEGV (11)"))
        assertTrue(formatted.contains("SEGV_MAPERR"))
        assertTrue(formatted.contains("fault addr 0xdeadbeef"))
        assertTrue(formatted.contains("Thread: RenderThread (tid=4242)"))
        assertTrue(formatted.contains("#00 pc 0x1234 /data/app/libeta_quickjs.so (eta_crash_fn+0x20)"))
        assertTrue(formatted.contains("#01 pc 0x5678 /apex/com.android.art/lib64/libart.so (caller_fn)"))
        assertTrue(formatted.contains("null pointer dereference"))
        assertFalse(formatted.contains("secret123"))
        assertTrue(formatted.contains("[REDACTED]"))
        assertFalse(formatted.contains('\u0000'))
    }

    @Test
    fun formatExitTraceStripsNulFromSelinuxLabelAndKeepsFullReport() {
        val frame = proto {
            varint(1, 0x42164cL)
            string(4, "android::uirenderer::RenderNode::prepareTreeImpl")
            string(6, "/system/lib64/libhwui.so")
        }
        val thread = proto {
            varint(1, 15791L)
            string(2, "RenderThread")
            bytes(4, frame)
        }
        val threadEntry = proto {
            varint(1, 15791L)
            bytes(2, thread)
        }
        val signal = proto {
            varint(1, 11L)
            string(2, "SIGSEGV")
            varint(3, 2L)
            string(4, "SEGV_ACCERR")
            varint(8, 1L)
            varint(9, 0x7be8c0ff40L)
        }
        val cause = proto {
            string(1, "stack pointer is not in a rw map; likely due to stack overflow.")
        }
        val tombstone = proto {
            varint(5, 15563L)
            varint(6, 15791L)
            string(8, "u:r:untrusted_app:s0:c235\u0000")
            bytes(10, signal)
            bytes(15, cause)
            bytes(16, threadEntry)
        }

        val formatted = CrashReportStore.formatExitTrace(ApplicationExitInfo.REASON_CRASH_NATIVE, tombstone)
        assertFalse(formatted.contains('\u0000'))
        assertTrue(formatted.contains("SELinux: u:r:untrusted_app:s0:c235"))
        assertTrue(formatted.contains("Signal: SIGSEGV (11), code 2 (SEGV_ACCERR)"))
        assertTrue(formatted.contains("Cause: stack pointer is not in a rw map"))
        assertTrue(formatted.contains("Thread: RenderThread (tid=15791)"))
    }

    @Test
    fun formatExitTraceFindsCrashingThreadBeyondFirst64Entries() {
        val signal = proto {
            varint(1, 11L)
            string(2, "SIGSEGV")
            varint(3, 2L)
            string(4, "SEGV_ACCERR")
        }
        val crashFrame = proto {
            varint(1, 0x42164cL)
            string(4, "RenderNode::prepareTreeImpl")
            string(6, "/system/lib64/libhwui.so")
        }
        val crashThread = proto {
            varint(1, 15791L)
            string(2, "RenderThread")
            bytes(4, crashFrame)
        }
        val tombstone = proto {
            varint(5, 15563L)
            varint(6, 15791L)
            bytes(10, signal)
            for (i in 0 until 80) {
                val otherTid = 1000L + i
                val otherThread = proto {
                    varint(1, otherTid)
                    string(2, "DefaultDispatch-$i")
                }
                bytes(16, proto {
                    varint(1, otherTid)
                    bytes(2, otherThread)
                })
            }
            bytes(16, proto {
                varint(1, 15791L)
                bytes(2, crashThread)
            })
        }

        val formatted = CrashReportStore.formatExitTrace(ApplicationExitInfo.REASON_CRASH_NATIVE, tombstone)
        assertTrue(formatted.contains("Thread: RenderThread (tid=15791)"))
        assertTrue(formatted.contains("RenderNode::prepareTreeImpl"))
        assertFalse(formatted.contains("DefaultDispatch-"))
    }

    @Test
    fun formatExitTraceKeepsPlainTextTracesIntact() {
        val text = "DALVIK THREADS (12):\n\"main\" prio=5 tid=1 Runnable"
        assertEquals(
            text,
            CrashReportStore.formatExitTrace(ApplicationExitInfo.REASON_ANR, text.toByteArray(Charsets.UTF_8)),
        )
    }

    private class ProtoBufWriter {
        private val out = ByteArrayOutputStream()

        fun varint(field: Int, value: Long) {
            writeRawVarint((field.toLong() shl 3) or 0L)
            writeRawVarint(value)
        }

        fun bytes(field: Int, payload: ByteArray) {
            writeRawVarint((field.toLong() shl 3) or 2L)
            writeRawVarint(payload.size.toLong())
            out.write(payload)
        }

        fun string(field: Int, value: String) {
            bytes(field, value.toByteArray(Charsets.UTF_8))
        }

        fun toByteArray(): ByteArray = out.toByteArray()

        private fun writeRawVarint(v: Long) {
            var cur = v
            while ((cur and 0x7FL.inv()) != 0L) {
                out.write(((cur.toInt() and 0x7F) or 0x80))
                cur = cur ushr 7
            }
            out.write(cur.toInt() and 0x7F)
        }
    }

    private fun proto(block: ProtoBufWriter.() -> Unit): ByteArray = ProtoBufWriter().apply(block).toByteArray()
}
