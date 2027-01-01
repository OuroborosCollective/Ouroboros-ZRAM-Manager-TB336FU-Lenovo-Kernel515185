-keep class org.ouroboroscollective.ozm.ShellProbe { public <init>(android.content.Context); *; }
-keep class org.ouroboroscollective.ozm.IReadProbe { *; }
-keepclassmembers class org.ouroboroscollective.ozm.ShellProbe { *; }
-dontwarn rikka.shizuku.**
# androidx.test referenziert Error-Prone-Annotationen nur als Compile-Metadaten.
# R8 wertet sie beim Minimieren des Test-APKs als fehlende Klassen.
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
-dontwarn javax.lang.model.**
