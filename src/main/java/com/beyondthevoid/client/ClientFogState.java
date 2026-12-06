package com.beyondthevoid.client;

/** Client-side copy of the active dimension's saved reality style. */
public final class ClientFogState {
    private static volatile int styleId = -1;

    private ClientFogState() {}

    public static int getStyleId() {
        return styleId;
    }

    public static void setStyleId(int value) {
        styleId = value < 0 ? -1 : value;
    }
}
