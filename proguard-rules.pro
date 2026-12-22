# Keep Android Manifest components
-keep class org.avium.messaging.MessagingApplication { *; }
-keep class org.avium.messaging.ui.MessagingActivity { *; }
-keep class org.avium.messaging.receiver.** { *; }
-keep class org.avium.messaging.service.** { *; }
-keep class androidx.core.content.FileProvider { *; }

# Keep ViewModels instantiated via reflection
-keepclassmembers class * extends androidx.lifecycle.ViewModel {
    public <init>(...);
}
-keepclassmembers class * extends androidx.lifecycle.AndroidViewModel {
    public <init>(android.app.Application);
}

# Kotlin & Compose runtime safety
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-dontwarn kotlin.**
-dontwarn kotlinx.coroutines.**
