# Compose, Media3 and Coil supply their own consumer rules.
# The Cast framework loads this exact class name from AndroidManifest metadata.
# Keep only this reflective entry point and its contract; avoid broad package keeps.
-keep class app.apexview.cast.CastOptionsProvider {
    public <init>();
    public com.google.android.gms.cast.framework.CastOptions getCastOptions(android.content.Context);
    public java.util.List getAdditionalSessionProviders(android.content.Context);
}
# NativeHotPath and the native engine entry points carry @Keep in source.
