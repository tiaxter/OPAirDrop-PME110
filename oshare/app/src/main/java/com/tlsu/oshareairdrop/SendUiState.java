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
                case 1006: return Text.get("send_done");
                case 1008: return Text.get("peer_declined");
                case 1009: case 1018: return Text.get("cancelled");
                case 1010: return Text.get("send_timeout");
                case 1013: return Text.get("peer_no_space");
                default: return Text.get("send_failed");
            }
        }
        if (cancelling) return Text.get("cancelling");
        if (awaitingConfirmation) return Text.get("await_confirm");
        String pending = AirDropPresentation.pendingLabel(status);
        if (pending != null) return pending;
        return status == 1005 ? Text.get("sending", progress + "%") : Text.get("preparing");
    }
    String capsule() { return status == 1005 && !terminal && !cancelling && !awaitingConfirmation ? progress + "%" : label(); }
}
