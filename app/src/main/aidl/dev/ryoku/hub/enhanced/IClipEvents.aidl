package dev.ryoku.hub.enhanced;

oneway interface IClipEvents {
    void ready(boolean protectedClip);
    void changed(@nullable String text);
    void failed();
}
