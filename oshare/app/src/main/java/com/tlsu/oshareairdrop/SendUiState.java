package com.tlsu.oshareairdrop;

/** One UI lifetime per submission, independent of the share Activity and peer discovery. */
final class SendUiState {
    final String session;
    int status, progress;
    boolean terminal, cancelling, awaitingConfirmation;
    SendUiState(String session) { this.session = session; }
    boolean matches(String token) { return session.equals(token); }
    boolean update(String token, int value, double percent, boolean finalFlag) {
        if (!matches(token) || terminal) return false;
        status = value;
        double measured = OutgoingTransfers.progress(percent);
        awaitingConfirmation = value == 1005 && measured >= 100;
        progress = value == 1006 ? 100 : (int) Math.min(99, measured);
        terminal = OutgoingTransfers.isTerminal(value, finalFlag);
        return true;
    }
    boolean submitted() {
        if (status != 0 || terminal) return false;
        status = 1001;
        return true;
    }
    String label() {
        if (terminal) {
            switch (status) {
                case 1006: return "Invio completato";
                case 1008: return "Rifiutato dal destinatario";
                case 1009: case 1018: return "Annullato";
                case 1010: return "Tempo di invio scaduto";
                case 1013: return "Spazio insufficiente sul destinatario";
                default: return "Invio non riuscito";
            }
        }
        if (cancelling) return "Annullamento";
        if (awaitingConfirmation) return "In attesa di conferma";
        String pending = AirDropPresentation.pendingLabel(status);
        if (pending != null) return pending;
        return status == 1005 ? "Invio in corso " + progress + "%" : "Preparazione dell'invio";
    }
    String capsule() { return status == 1005 && !terminal && !cancelling && !awaitingConfirmation ? progress + "%" : label(); }
}
