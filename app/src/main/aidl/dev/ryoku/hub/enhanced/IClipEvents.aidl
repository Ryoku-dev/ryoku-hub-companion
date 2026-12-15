package dev.ryoku.hub.enhanced;

interface IClipEvents {
    oneway void ready(boolean protectedClip);
    oneway void changed(@nullable String text);
    oneway void failed();
    boolean unlocked();
}
