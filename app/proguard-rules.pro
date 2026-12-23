# Keep Jetpack Glance ActionCallback subclasses invoked via reflection
-keep class * implements androidx.glance.appwidget.action.ActionCallback { public <init>(); }
