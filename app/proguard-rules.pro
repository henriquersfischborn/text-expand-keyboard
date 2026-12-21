## ProGuard/R8 rules for Expansor.

# kotlinx.serialization: generated serializers are looked up by name on the companion.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.expansor.keyboard.**$$serializer { *; }
-keepclassmembers class com.expansor.keyboard.** {
    *** Companion;
}
-keepclasseswithmembers class com.expansor.keyboard.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# The IME service is instantiated by the framework by name.
-keep class com.expansor.keyboard.ime.ExpansorIme { *; }

# InputMethodService lifecycle methods are called reflectively by the framework.
-keepclassmembers class * extends android.inputmethodservice.InputMethodService {
    public <init>(...);
}

# View classes inflated from XML keep their (Context, AttributeSet) constructors.
-keepclasseswithmembers class * extends android.view.View {
    public <init>(android.content.Context, android.util.AttributeSet);
}
