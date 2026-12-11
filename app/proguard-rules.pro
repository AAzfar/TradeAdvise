# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-keepclassmembers @kotlinx.serialization.Serializable class com.tradeadvise.app.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
