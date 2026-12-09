# Eigene Klassen vollstaendig behalten (CarAppServices, Screens, Services werden
# vom System per Name geladen; Stacktraces in debug.log bleiben lesbar).
-keep class de.mib2mods.** { *; }
-keepattributes SourceFile,LineNumberTable
-dontwarn org.jetbrains.annotations.**

# LSPosed-Modul: Xposed-Klassen gibt es nur zur Laufzeit im Zielprozess
-dontwarn de.robv.android.xposed.**
