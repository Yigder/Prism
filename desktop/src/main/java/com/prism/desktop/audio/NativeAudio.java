package com.prism.desktop.audio;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** JNI entry points. Native callback never calls Java. */
public final class NativeAudio {
    private NativeAudio() {}
    static {
        try {
            Path dir = Files.createTempDirectory("prism-audio-");
            Path dll = dir.resolve("prism_audio.dll");
            dir.toFile().deleteOnExit(); dll.toFile().deleteOnExit();
            try (var in = NativeAudio.class.getResourceAsStream("/native/prism_audio.dll")) {
                if (in == null) throw new IOException("Bundled native audio library is missing");
                Files.copy(in, dll, StandardCopyOption.REPLACE_EXISTING);
            }
            System.load(dll.toAbsolutePath().toString());
        } catch (IOException e) { throw new ExceptionInInitializerError(e); }
    }
    public static native long mediaOpen(long hwnd);
    public static native void mediaUpdate(long handle, String title, String artist, boolean playing, boolean active, boolean next, boolean previous);
    public static native int mediaCommand(long handle);
    public static native void mediaClose(long handle);
    public static native String[] devices();
    public static native long openSelected(String id);
    public static native boolean stopped(long handle);
    public static native long open();
    public static native void close(long handle);
    public static native void pause(long handle, boolean paused);
    public static native void volume(long handle, float volume);
    public static native long queued(long handle);
    public static native long consumed(long handle);
    public static native long underruns(long handle);
    public static native int write(long handle, float[] samples, int frameOffset, int frames);
    public static native long sonicOpen(float speed,float pitch);
    public static native void sonicClose(long handle);
    public static native boolean sonicWrite(long handle,float[] data,int frames);
    public static native int sonicRead(long handle,float[] data);
    public static native boolean sonicFlush(long handle);
    public static native byte[] dpapi(byte[] data,boolean encrypt);
}
