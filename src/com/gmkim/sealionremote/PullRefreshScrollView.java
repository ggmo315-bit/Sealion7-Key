package com.gmkim.sealionremote;

import android.content.Context;
import android.view.MotionEvent;
import android.widget.ScrollView;

/** ScrollView that reports a downward pull while already at the top. */
final class PullRefreshScrollView extends ScrollView {
    interface OnPullRefresh {
        void onPullRefresh();
    }

    private float downY;
    private boolean armed;
    private boolean fired;
    private OnPullRefresh listener;

    PullRefreshScrollView(Context context) {
        super(context);
    }

    void setOnPullRefreshListener(OnPullRefresh l) {
        this.listener = l;
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (ev != null) {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downY = ev.getY();
                    armed = getScrollY() == 0;
                    fired = false;
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (armed && !fired && getScrollY() == 0
                            && ev.getY() - downY > 90f * getResources().getDisplayMetrics().density) {
                        fired = true;
                        armed = false;
                        if (listener != null) listener.onPullRefresh();
                    }
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    armed = false;
                    break;
                default:
                    break;
            }
        }
        return super.dispatchTouchEvent(ev);
    }
}
