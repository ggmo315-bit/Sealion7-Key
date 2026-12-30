package com.gmkim.sealionremote;

public class WidgetLock extends BaseActionWidgetProvider {
    @Override String actionId() { return "lock"; }
    @Override int iconRes() { return R.drawable.ic_lock; }
    @Override int iconColor() { return 0xFF4FC3F7; }
}
