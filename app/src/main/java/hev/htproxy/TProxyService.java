package hev.htproxy;

/** واجهة JNI لمكتبة hev-socks5-tunnel (يجب أن يبقى الاسم والحزمة كما هما). */
public class TProxyService {
    static { System.loadLibrary("hev-socks5-tunnel"); }
    public static native void TProxyStartService(String configPath, int fd);
    public static native void TProxyStopService();
    public static native long[] TProxyGetStats();
}
