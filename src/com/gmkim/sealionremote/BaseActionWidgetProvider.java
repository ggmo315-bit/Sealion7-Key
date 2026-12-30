package com.gmkim.sealionremote;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

/** Shared one-tap home screen widget: a large icon only, tap runs one remote command. */
abstract class BaseActionWidgetProvider extends AppWidgetProvider {
    static final String ACTION_CLICK = "com.gmkim.sealionremote.WIDGET_CLICK";

    abstract String actionId();

    abstract int iconRes();

    abstract int iconColor();

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] appWidgetIds) {
        for (int id : appWidgetIds) updateOne(context, manager, id);
    }

    private String labelFor() {
        switch (actionId()) {
            case "depart": return "출차 준비";
            case "unlock": return "잠금 해제";
            case "lock": return "잠금";
            case "air_on": return "공조 켜기";
            case "air_off": return "공조 끄기";
            default: return "";
        }
    }

    private void updateOne(Context context, AppWidgetManager manager, int id) {
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget_button);
        views.setImageViewResource(R.id.widget_icon, iconRes());
        views.setInt(R.id.widget_icon, "setColorFilter", iconColor());
        views.setTextViewText(R.id.widget_label, labelFor());
        Intent click = new Intent(context, getClass());
        click.setAction(ACTION_CLICK);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (android.os.Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pi = PendingIntent.getBroadcast(context, getClass().getName().hashCode(), click, flags);
        views.setOnClickPendingIntent(R.id.widget_icon, pi);
        manager.updateAppWidget(id, views);
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        super.onReceive(context, intent);
        if (context == null || intent == null) return;
        if (!ACTION_CLICK.equals(intent.getAction())) return;
        final Context app = context.getApplicationContext();
        final PendingResult pending = goAsync();
        final String action = actionId();
        new Thread(() -> {
            try {
                WidgetExecutor.run(app, action);
            } finally {
                pending.finish();
            }
        }).start();
    }
}
