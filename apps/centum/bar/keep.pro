# SystemUI finds these classes by name and reads their annotations.
-keepattributes RuntimeVisibleAnnotations
-keep class org.centumos.bar.BarPlugin { <init>(); }
-keep class org.centumos.bar.EdgePlugin { <init>(); }
-dontwarn com.android.systemui.plugins.**
