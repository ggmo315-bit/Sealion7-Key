package com.gmkim.sealionremote;

public class WidgetUnlock extends BaseActionWidgetProvider {
    @Override String actionId() { return "unlock"; }
    @Override int iconRes() { return R.drawable.ic_lock_open; }
    @Override int iconColor() { return 0xFF4FC3F7; }
}
