package com.gmkim.sealionremote;

/** Not a home-screen widget: only the notification's "cancel depart" tap (climate off, then lock). */
public class WidgetDepartCancel extends BaseActionWidgetProvider {
    @Override String actionId() { return "depart_cancel"; }
    @Override int iconRes() { return R.drawable.ic_power_settings_new; }
    @Override int iconColor() { return 0xFF90A4AE; }
}
