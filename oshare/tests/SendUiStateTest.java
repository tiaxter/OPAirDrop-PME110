package com.tlsu.oshareairdrop;

public final class SendUiStateTest {
    static void check(boolean ok, String reason) { if (!ok) throw new AssertionError(reason); }
    public static void main(String[] args) {
        SendUiState task = new SendUiState("new-session");
        check(task.label().equals("Preparazione dell'invio"), "staging label");
        check(!task.update("old-session", 1006, 100, true), "old callback changed new task");
        check(task.submitted(), "submission not shown");
        check(task.label().equals("Connessione al destinatario"), "submission claimed receiver invitation");
        task.update(task.session, 1003, 0, false);
        check(task.label().equals("In attesa del destinatario"), "waiting label");
        task.update(task.session, 1005, 42.9, false);
        check(task.capsule().equals("42%"), "progress");
        check(!task.submitted() && task.status == 1005, "late submission regressed progress");
        task.update(task.session, 1005, 100, false);
        check(!task.terminal && task.progress == 99 && task.awaitingConfirmation,
                "buffered sender progress claimed completion");
        check(task.label().equals("In attesa di conferma") && task.capsule().equals("In attesa di conferma"),
                "sender must wait for remote completion");
        task.cancelling = true;
        check(task.capsule().equals("Annullamento in corso"), "cancel state");
        task.update(task.session, 1006, 99, false);
        check(task.terminal && task.progress == 100 && !task.awaitingConfirmation
                && task.label().equals("Invio completato"), "success normalization");
        check(!task.update(task.session, 1005, 20, false), "terminal task revived");
        check(!task.submitted(), "late submission revived result");
        int[] statuses = {1008,1009,1018,1010,1013,1007};
        String[] labels = {"Rifiutato dal destinatario","Annullato","Annullato","Tempo di invio scaduto","Spazio insufficiente sul dispositivo del destinatario","Invio non riuscito"};
        for (int i = 0; i < statuses.length; i++) {
            SendUiState result = new SendUiState("result");
            result.update("result", statuses[i], Double.NaN, false);
            check(result.terminal && result.label().equals(labels[i]), "terminal mapping " + statuses[i]);
        }
        SendUiState unknown = new SendUiState("unknown");
        unknown.update("unknown", 9999, Double.POSITIVE_INFINITY, true);
        check(unknown.terminal && unknown.progress == 0 && unknown.label().equals("Invio non riuscito"), "unknown final status");
        SendUiState other = new SendUiState("other-device");
        other.update("other-device", 1005, 23, false);
        check(!other.terminal && task.terminal, "concurrent UI states mixed");
        System.out.println("SendUiState: phases, stale/late events, cancel, result and concurrent task regressions passed");
    }
}
