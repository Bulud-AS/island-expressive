# Components are retained by the Android manifest. Keep diagnostic dump names for adb QA.
-keepclassmembers class jp.bulud.island.IslandService { protected void dump(...); }
-keepclassmembers class jp.bulud.island.LocalAdbService { protected void dump(...); }
# Conscrypt retains adapters for pre-Android-5 devices. Our minimum API is 29.
-dontwarn com.android.org.conscrypt.SSLParametersImpl
-dontwarn org.apache.harmony.xnet.provider.jsse.SSLParametersImpl
