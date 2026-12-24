package desktop.os

import com.sun.jna.Callback
import com.sun.jna.CallbackReference
import com.sun.jna.Function
import com.sun.jna.Memory
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.ptr.PointerByReference
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue

/** A window procedure of our own (public for JNA). */
interface ThumbWindowProc : Callback {
    fun callback(hwnd: Pointer?, message: Int, wParam: Long, lParam: Long): Long
}

/** THUMBBUTTON's layout on 64-bit Windows. */
internal object ThumbStruct {
    const val SIZE = 552
    const val MASK = 0L
    const val ID = 4L
    const val ICON = 16L
    const val TIP = 24L
    /** WCHARs, the ending zero included. */
    const val TIP_CHARS = 260
    const val FLAGS = 544L
    /** THB_ICON, THB_TOOLTIP, THB_FLAGS. */
    const val MASK_USED = 0x2 or 0x4 or 0x8
}

/**
 * The window procedure hook and ITaskbarList3 for the window [hwnd] (desktop.os.ThumbNative). The hook goes on top of
 * the window's own procedure and passes everything on to it, bar our buttons' clicks.
 */
internal class TaskbarNative(private val hwnd: Pointer) : ThumbNative {
    @Volatile private var listener: ((ThumbEvent) -> Unit)? = null
    @Volatile private var previous: Pointer? = null
    private var proc: ThumbWindowProc? = null
    private var taskbar: ComPtr? = null

    private val created = registerMessage("TaskbarButtonCreated")
    private val wakeMessage = registerMessage("PrismThumbButtons")

    override fun listen(on: (ThumbEvent) -> Unit) {
        val ours = object : ThumbWindowProc {
            override fun callback(hwnd: Pointer?, message: Int, wParam: Long, lParam: Long): Long {
                var event: ThumbEvent? = null
                try {
                    event = thumbEvent(message, wParam, created, wakeMessage)
                    event?.let { listener?.invoke(it) }
                } catch (t: Throwable) {
                    logThumbs("message: $t")
                }
                // Ours alone; everything else is the window's as before.
                if (event is ThumbEvent.Click) return 0
                val next = previous
                if (event == ThumbEvent.Gone) unhook()
                return callWindowProc.invokeLong(arrayOf(next, hwnd, message, wParam, lParam))
            }
        }
        proc = ours
        // Kept for the rest of the run, whatever happens: Windows must never call into freed memory.
        kept.add(ours)
        listener = on
        // Read first: the window's thread may call ours before SetWindowLongPtr has returned.
        previous = getWindowLong.invokePointer(arrayOf(hwnd, GWLP_WNDPROC)) ?: error("no window procedure")
        val before = setWindowLong.invokePointer(arrayOf(hwnd, GWLP_WNDPROC, ours))
        if (before == null) {
            listener = null
            error("the window couldn't be hooked")
        }
        previous = before
    }

    override fun wake() {
        postMessage.invokeInt(arrayOf(hwnd, wakeMessage, 0L, 0L))
    }

    override fun add(buttons: List<ThumbState>) = send(ADD_BUTTONS, buttons)
    override fun update(buttons: List<ThumbState>) = send(UPDATE_BUTTONS, buttons)

    override fun release() {
        listener = null
        taskbar?.let { taskbar = null; it.release() }
        unhook()
    }

    /** Only while ours is still on top: hooked over by another, ours stays and just passes on. */
    private fun unhook() {
        listener = null
        val ours = proc ?: return
        val before = previous ?: return
        if (getWindowLong.invokePointer(arrayOf(hwnd, GWLP_WNDPROC)) == CallbackReference.getFunctionPointer(ours)) {
            setWindowLong.invokePointer(arrayOf(hwnd, GWLP_WNDPROC, before))
        }
    }

    private fun taskbar(): ComPtr = taskbar ?: run {
        val out = PointerByReference()
        WinRt.check(createInstance.invokeInt(arrayOf(CLSID_TASKBAR.memory(), null, CLSCTX_INPROC_SERVER, IID_TASKBAR3.memory(), out)), "CoCreateInstance(TaskbarList)")
        val made = ComPtr(out.value)
        try {
            made.invoke(HR_INIT, "HrInit")
        } catch (t: Throwable) {
            made.release()
            throw t
        }
        made.also { taskbar = it }
    }

    private fun send(slot: Int, buttons: List<ThumbState>): Boolean {
        val bar = taskbar()
        val data = Memory((ThumbStruct.SIZE * buttons.size).toLong()).apply { clear() }
        val icons = mutableListOf<Pointer>()
        try {
            buttons.forEachIndexed { i, b ->
                val at = (ThumbStruct.SIZE * i).toLong()
                val icon = createIcon(b.icon).also { icons += it }
                data.setInt(at + ThumbStruct.MASK, ThumbStruct.MASK_USED)
                data.setInt(at + ThumbStruct.ID, b.button.id)
                data.setPointer(at + ThumbStruct.ICON, icon)
                val tip = b.tip.take(ThumbStruct.TIP_CHARS - 1).toCharArray()
                data.write(at + ThumbStruct.TIP, tip, 0, tip.size)
                data.setInt(at + ThumbStruct.FLAGS, 0) // THBF_ENABLED
            }
            return bar.call(slot, hwnd, buttons.size, data) >= 0
        } finally {
            // Windows keeps copies of its own.
            icons.forEach { destroyIcon.invokeInt(arrayOf(it)) }
        }
    }

    private fun createIcon(icon: ThumbIcon): Pointer {
        val size = icon.size
        // BITMAPINFOHEADER: 32 bits a pixel, a negative height for top row first.
        val header = Memory(44).apply { clear(); setInt(0, 40); setInt(4, size); setInt(8, -size); setShort(12, 1); setShort(14, 32) }
        val bits = PointerByReference()
        val color = createDib.invokePointer(arrayOf(null, header, 0, bits, null, 0)) ?: error("no bitmap for an icon")
        var mask: Pointer? = null
        try {
            bits.value.write(0, icon.pixels, 0, size * size)
            val empty = Memory(((size + 15) / 16 * 2 * size).toLong()).apply { clear() }
            mask = createBitmap.invokePointer(arrayOf(size, size, 1, 1, empty)) ?: error("no mask for an icon")
            // ICONINFO: fIcon, the hotspot, the mask, the color.
            val info = Memory(32).apply { clear(); setInt(0, 1); setPointer(16, mask); setPointer(24, color) }
            return createIconIndirect.invokePointer(arrayOf(info)) ?: error("no icon")
        } finally {
            deleteObject.invokeInt(arrayOf(color))
            mask?.let { deleteObject.invokeInt(arrayOf(it)) }
        }
    }

    private companion object {
        const val GWLP_WNDPROC = -4
        const val CLSCTX_INPROC_SERVER = 1
        // ITaskbarList3's vtable slots.
        const val HR_INIT = 3
        const val ADD_BUTTONS = 15
        const val UPDATE_BUTTONS = 16
        val CLSID_TASKBAR = Guid("56FDF344-FD6D-11d0-958A-006097C9A090")
        val IID_TASKBAR3 = Guid("ea1afb91-9e28-4b86-90e9-9e9f8a5eefaf")

        /** Every procedure ever hooked in (one a window). */
        val kept = ConcurrentLinkedQueue<ThumbWindowProc>()
        private val functions = ConcurrentHashMap<String, Function>()

        fun fn(library: String, name: String): Function =
            functions.getOrPut("$library.$name") { NativeLibrary.getInstance(library).getFunction(name) }

        val getWindowLong get() = fn("user32", "GetWindowLongPtrW")
        val setWindowLong get() = fn("user32", "SetWindowLongPtrW")
        val callWindowProc get() = fn("user32", "CallWindowProcW")
        val postMessage get() = fn("user32", "PostMessageW")
        val createIconIndirect get() = fn("user32", "CreateIconIndirect")
        val destroyIcon get() = fn("user32", "DestroyIcon")
        val createDib get() = fn("gdi32", "CreateDIBSection")
        val createBitmap get() = fn("gdi32", "CreateBitmap")
        val deleteObject get() = fn("gdi32", "DeleteObject")
        val createInstance get() = fn("ole32", "CoCreateInstance")

        fun registerMessage(name: String): Int =
            fn("user32", "RegisterWindowMessageW").invokeInt(arrayOf(WString(name))).also { check(it != 0) { "no message $name" } }
    }
}
