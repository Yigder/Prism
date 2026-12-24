package desktop.os

import com.sun.jna.Function
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.Guid
import com.sun.jna.platform.win32.Ole32
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference

/**
 * The name of the sound device Windows plays to ("Speakers (Realtek(R) Audio)"), for the line under the player's controls
 * (Settings → Player → Output device). Read from Windows' Core Audio (IMMDeviceEnumerator → the default render device's
 * friendly name) through COM vtables with JNA, read only. Null off Windows or when it can't be read. Prism plays to the
 * system's default device unless one was picked (desktop.player.OutputChoice, which picks from [all]).
 */
object OutputDeviceName {
    private val CLSID_ENUMERATOR = Guid.GUID.fromString("{BCDE0395-E52F-467C-8E3D-C4579291692E}")
    private val IID_ENUMERATOR = Guid.GUID.fromString("{A95664D2-9614-4F35-A746-DE8DB63617E6}")
    private val PKEY_FRIENDLY_NAME = Guid.GUID.fromString("{A45C254E-DF1C-4EFD-8020-67D146A850E0}")
    private const val PID_FRIENDLY_NAME = 14
    private const val CLSCTX_ALL = 0x17
    private const val VT_LPWSTR = 31
    private const val DEVICE_STATE_ACTIVE = 1

    /** Reads the name now (a few milliseconds); call it off the UI thread. */
    fun read(): String? {
        if (!System.getProperty("os.name").orEmpty().startsWith("Windows")) return null
        return runCatching { withEnumerator(::readDefault) }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    /**
     * The names of every device Windows can play to now (plugged in and not turned off in its sound settings), in its order;
     * null off Windows or when the list can't be read. As [read], off the UI thread.
     */
    fun all(): List<String>? {
        if (!System.getProperty("os.name").orEmpty().startsWith("Windows")) return null
        return runCatching { withEnumerator(::readAll) }.getOrNull()
    }

    private fun vcall(obj: Pointer, index: Int, vararg args: Any?): Int {
        val vtable = obj.getPointer(0)
        val fn = Function.getFunction(vtable.getPointer(index.toLong() * Native.POINTER_SIZE), Function.ALT_CONVENTION)
        return fn.invokeInt(arrayOf<Any?>(obj, *args))
    }

    private fun release(obj: Pointer?) { if (obj != null) vcall(obj, 2) }

    private fun <T> withEnumerator(block: (Pointer) -> T?): T? {
        val init = Ole32.INSTANCE.CoInitializeEx(null, Ole32.COINIT_MULTITHREADED).toInt()
        try {
            val enumRef = PointerByReference()
            if (Ole32.INSTANCE.CoCreateInstance(CLSID_ENUMERATOR, null, CLSCTX_ALL, IID_ENUMERATOR, enumRef).toInt() < 0) return null
            val enumerator = enumRef.value
            return try { block(enumerator) } finally { release(enumerator) }
        } finally {
            if (init == 0 || init == 1) Ole32.INSTANCE.CoUninitialize()
        }
    }

    private fun readDefault(enumerator: Pointer): String? {
        val devRef = PointerByReference()
        // GetDefaultAudioEndpoint(eRender, eMultimedia)
        if (vcall(enumerator, 4, 0, 1, devRef) < 0) return null
        val device = devRef.value
        return try { nameOf(device) } finally { release(device) }
    }

    private fun readAll(enumerator: Pointer): List<String>? {
        val listRef = PointerByReference()
        // EnumAudioEndpoints(eRender, DEVICE_STATE_ACTIVE)
        if (vcall(enumerator, 3, 0, DEVICE_STATE_ACTIVE, listRef) < 0) return null
        val list = listRef.value
        try {
            val count = IntByReference()
            // IMMDeviceCollection::GetCount
            if (vcall(list, 3, count) < 0) return null
            return (0 until count.value).mapNotNull { i ->
                val devRef = PointerByReference()
                // IMMDeviceCollection::Item (gone since the count: left out)
                if (vcall(list, 4, i, devRef) < 0) return@mapNotNull null
                val device = devRef.value
                try { nameOf(device)?.takeIf { it.isNotBlank() } } finally { release(device) }
            }
        } finally { release(list) }
    }

    /** An IMMDevice's friendly name. */
    private fun nameOf(device: Pointer): String? {
        val storeRef = PointerByReference()
        // OpenPropertyStore(STGM_READ)
        if (vcall(device, 4, 0, storeRef) < 0) return null
        val store = storeRef.value
        try {
            val key = Memory(20)
            PKEY_FRIENDLY_NAME.write()
            key.write(0, PKEY_FRIENDLY_NAME.pointer.getByteArray(0, 16), 0, 16)
            key.setInt(16, PID_FRIENDLY_NAME)
            val value = Memory(24).apply { clear() }
            // IPropertyStore::GetValue
            if (vcall(store, 5, key, value) < 0) return null
            return try {
                if (value.getShort(0).toInt() == VT_LPWSTR) value.getPointer(8)?.getWideString(0) else null
            } finally {
                runCatching { com.sun.jna.NativeLibrary.getInstance("ole32").getFunction("PropVariantClear").invokeInt(arrayOf(value)) }
            }
        } finally { release(store) }
    }
}
