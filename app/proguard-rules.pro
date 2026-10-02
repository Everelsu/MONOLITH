# MONOLITH — правила сжатия релизной сборки.

# Room генерирует реализации DAO по именам сущностей.
-keep class app.monolith.data.local.** { *; }

# kotlinx.serialization: сериализаторы находятся через companion-объекты.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class app.monolith.** {
    *** Companion;
}
-keepclasseswithmembers class app.monolith.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Argon2 грузится через JNI — имена менять нельзя.
-keep class com.lambdapioneer.argon2kt.** { *; }

# SQLCipher.
-keep class net.zetetic.database.** { *; }

# BouncyCastle тянет провайдеры, которых на Android нет.
-dontwarn javax.naming.**
-dontwarn org.bouncycastle.jsse.**

# Tink (приезжает с androidx.security.crypto) ссылается на аннотации
# errorprone. Они нужны только компилятору и в рантайме отсутствуют.
-dontwarn com.google.errorprone.annotations.**
