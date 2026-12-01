# Keep Shizuku UserService entry point and AIDL interfaces under R8 optimization.
-keep public class com.quyetgd.keyvieweroverlay.TouchReaderUserService {
    public <init>();
    public <init>(android.content.Context);
}
-keep class com.quyetgd.keyvieweroverlay.ITouchReaderService { *; }
-keep class com.quyetgd.keyvieweroverlay.ITouchReaderService$Stub { *; }
-keep class * implements android.os.IInterface { *; }
