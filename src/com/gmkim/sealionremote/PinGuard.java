package com.gmkim.sealionremote;

import android.content.Context;

/** Verifies the control PIN without burning attempts: a refused PIN pauses every caller. */
final class PinGuard {
    private PinGuard() {
    }

    static void verify(Context c, BydApi api, String vin, String pinHash) throws Exception {
        if (Prefs.pinBlocked(c)) {
            throw new Exception("제어 PIN 오류로 " + Prefs.pinBlockMinutes(c)
                    + "분간 멈췄어요. 앱을 열어 PIN을 확인해 주세요");
        }
        try {
            api.verifyControlPassword(vin, pinHash);
        } catch (BydApi.ApiException e) {
            if (BydApi.isPinError(e)) {
                Prefs.recordPinFailure(c);
                Prefs.blockPinFor(c, 10L * 60L * 1000L);
            }
            throw e;
        }
    }
}
