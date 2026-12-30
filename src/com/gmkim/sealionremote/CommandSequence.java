package com.gmkim.sealionremote;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Runs a chain of remote control commands one after another. A failed step no
 * longer aborts the chain, so a critical later step (for example LOCKDOOR after
 * CLOSEWINDOW failed) is still attempted, and every step's outcome is reported.
 */
final class CommandSequence {

    interface ContinueCheck {
        boolean shouldContinue();
    }

    static class Outcome {
        final String type;
        final String label;
        final boolean ok;
        final boolean unknown;
        final boolean skipped;
        final String why;

        Outcome(String type, String label, boolean ok, boolean unknown, boolean skipped, String why) {
            this.type = type;
            this.label = label;
            this.ok = ok;
            this.unknown = unknown;
            this.skipped = skipped;
            this.why = why;
        }
    }

    private CommandSequence() {
    }

    static List<Outcome> run(BydApi api, String vin, String pinHash,
                             String[] types, String[] labels, Map<String, Object> lastParams,
                             ContinueCheck check, long pauseMs) {
        @SuppressWarnings("unchecked")
        Map<String, Object>[] perStep = new Map[types.length];
        if (types.length > 0) perStep[types.length - 1] = lastParams;
        return run(api, vin, pinHash, types, labels, perStep, check, pauseMs);
    }

    static List<Outcome> run(BydApi api, String vin, String pinHash,
                             String[] types, String[] labels, Map<String, Object>[] paramsList,
                             ContinueCheck check, long pauseMs) {
        List<Outcome> out = new ArrayList<>();
        for (int i = 0; i < types.length; i++) {
            String label = labels != null && i < labels.length ? labels[i] : types[i];
            if (i > 0 && check != null && !check.shouldContinue()) {
                out.add(new Outcome(types[i], label, false, false, true, "세션이 종료되어 실행하지 않음"));
                continue;
            }
            Map<String, Object> params = (paramsList != null && i < paramsList.length) ? paramsList[i] : null;
            try {
                BydApi.CommandResult r = api.command(vin, types[i], params, pinHash);
                if (r.success) {
                    out.add(new Outcome(types[i], label, true, false, false, null));
                } else if (r.unknown) {
                    out.add(new Outcome(types[i], label, false, true, false,
                            r.message == null ? "결과를 확인하지 못했어요" : r.message));
                } else {
                    out.add(new Outcome(types[i], label, false, false, false,
                            r.message == null ? "차량이 응답하지 않았어요" : r.message));
                }
            } catch (BydApi.ApiException e) {
                out.add(new Outcome(types[i], label, false, false, false, BydApi.describeError(e)));
            } catch (Exception e) {
                out.add(new Outcome(types[i], label, false, false, false,
                        e.getMessage() == null ? "오류" : e.getMessage()));
            }
            if (i < types.length - 1 && pauseMs > 0) {
                try {
                    Thread.sleep(pauseMs);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        return out;
    }
}
