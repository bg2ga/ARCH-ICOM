package main

/*
#include <jni.h>
#include <stdlib.h>
static inline char* stringChars(JNIEnv* e, jstring s) { return (char*)(*e)->GetStringUTFChars(e,s,NULL); }
static inline void releaseChars(JNIEnv* e, jstring s, char* p) { (*e)->ReleaseStringUTFChars(e,s,p); }
static inline jstring newString(JNIEnv* e, char* p) { return (*e)->NewStringUTF(e,p); }
static inline int lengthOf(JNIEnv* e, jbyteArray a) { return (*e)->GetArrayLength(e,a); }
static inline void copyIn(JNIEnv* e, jbyteArray a, jint off, jint len, void* p) { (*e)->GetByteArrayRegion(e,a,off,len,p); }
static inline void copyOut(JNIEnv* e, jbyteArray a, jint off, jint len, void* p) { (*e)->SetByteArrayRegion(e,a,off,len,p); }
*/
import "C"
import (
	"net"
	"runtime"
	"runtime/debug"
	"strconv"
	"strings"
	"sync/atomic"
	"unsafe"

	"tailscale.com/net/netmon"
)

var client node
var interfaces atomic.Pointer[[]netmon.Interface]

func init() {
	runtime.GOMAXPROCS(min(runtime.GOMAXPROCS(0), 3))
	debug.SetMemoryLimit(80 << 20)
	// Recent Android versions block netlink interface enumeration for app UIDs.
	netmon.RegisterInterfaceGetter(func() ([]netmon.Interface, error) {
		if v := interfaces.Load(); v != nil {
			return append([]netmon.Interface(nil), (*v)...), nil
		}
		return nil, nil
	})
}
func updateInterfaces(snapshot string) {
	var next []netmon.Interface
	lines := strings.Split(snapshot, "\n")
	netmon.UpdateLastKnownDefaultRouteInterface(lines[0])
	for _, line := range lines[1:] {
		f := strings.Fields(line)
		if len(f) < 4 {
			continue
		}
		idx, _ := strconv.Atoi(f[1])
		mtu, _ := strconv.Atoi(f[2])
		flags := net.FlagUp | net.FlagRunning
		if f[0] == "lo" {
			flags |= net.FlagLoopback
		}
		entry := netmon.Interface{Interface: &net.Interface{Index: idx, MTU: mtu, Name: f[0], Flags: flags}, AltAddrs: []net.Addr{}}
		for _, str := range f[3:] {
			ip, mask, err := net.ParseCIDR(str)
			if err != nil {
				continue
			}
			mask.IP = ip
			entry.AltAddrs = append(entry.AltAddrs, mask)
		}
		next = append(next, entry)
	}
	interfaces.Store(&next)
}

func chars(env *C.JNIEnv, val C.jstring) string {
	p := C.stringChars(env, val)
	if p == nil {
		return ""
	}
	defer C.releaseChars(env, val, p)
	return C.GoString(p)
}

//export Java_uk_hamdigital_tailnet_ArchTsNative_command
func Java_uk_hamdigital_tailnet_ArchTsNative_command(env *C.JNIEnv, cl C.jclass, dir, action, name, snapshot C.jstring) C.jstring {
	runtime.LockOSThread()
	defer runtime.UnlockOSThread()
	info := chars(env, snapshot)
	if info != "" {
		updateInterfaces(info)
	}
	s := C.CString(client.command(chars(env, dir), chars(env, action), chars(env, name)))
	defer C.free(unsafe.Pointer(s))
	return C.newString(env, s)
}

//export Java_uk_hamdigital_tailnet_ArchTsNative_open
func Java_uk_hamdigital_tailnet_ArchTsNative_open(env *C.JNIEnv, cl C.jclass, host C.jstring, port C.jint) C.jlong {
	runtime.LockOSThread()
	defer runtime.UnlockOSThread()
	return C.jlong(client.open(chars(env, host), int(port)))
}

//export Java_uk_hamdigital_tailnet_ArchTsNative_close
func Java_uk_hamdigital_tailnet_ArchTsNative_close(env *C.JNIEnv, cl C.jclass, id C.jlong) {
	client.closeSocket(int64(id))
}

func valid(env *C.JNIEnv, a C.jbyteArray, off, count C.jint) bool {
	return off >= 0 && count > 0 && count <= 65507 && int64(off)+int64(count) <= int64(C.lengthOf(env, a))
}

//export Java_uk_hamdigital_tailnet_ArchTsNative_send
func Java_uk_hamdigital_tailnet_ArchTsNative_send(env *C.JNIEnv, cl C.jclass, id C.jlong, port C.jint, a C.jbyteArray, off, count C.jint) C.jint {
	runtime.LockOSThread()
	defer runtime.UnlockOSThread()
	if !valid(env, a, off, count) {
		return -1
	}
	b := make([]byte, int(count))
	C.copyIn(env, a, off, count, unsafe.Pointer(&b[0]))
	return C.jint(client.write(int64(id), int(port), b))
}

//export Java_uk_hamdigital_tailnet_ArchTsNative_receive
func Java_uk_hamdigital_tailnet_ArchTsNative_receive(env *C.JNIEnv, cl C.jclass, id C.jlong, a C.jbyteArray, off, count C.jint) C.jlong {
	runtime.LockOSThread()
	defer runtime.UnlockOSThread()
	if !valid(env, a, off, count) {
		return -1
	}
	b := make([]byte, int(count))
	result := client.read(int64(id), b)
	if result < 0 {
		return -1
	}
	C.copyOut(env, a, off, C.jint(result&65535), unsafe.Pointer(&b[0]))
	return C.jlong(result)
}
