package uk.hamdigital.tailnet;

import androidx.annotation.Keep;

/** Library is loaded on an IO worker only after a user opts in. */
@Keep
final class ArchTsNative {
    private ArchTsNative() {}
    static native String command(String stateDir, String action, String host, String interfaces);
    static native long open(String endpoint, int port);
    static native void close(long handle);
    static native int send(long handle, int port, byte[] data, int offset, int length);
    static native long receive(long handle, byte[] data, int offset, int length);
}
