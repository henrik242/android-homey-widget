# Libraries ship their own consumer rules (kotlinx.serialization, Ktor, OkHttp, Glance).

# Glance creates action callbacks by reflection, with the no-argument constructor. R8 full mode
# removes that constructor unless it is kept.
-keep class * implements androidx.glance.appwidget.action.ActionCallback {
    public <init>();
}
