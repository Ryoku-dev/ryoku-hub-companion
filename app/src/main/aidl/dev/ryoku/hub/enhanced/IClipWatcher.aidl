package dev.ryoku.hub.enhanced;

import dev.ryoku.hub.enhanced.IClipEvents;

oneway interface IClipWatcher {
    void watch(IClipEvents events) = 1;
    void destroy() = 16777114;
}
