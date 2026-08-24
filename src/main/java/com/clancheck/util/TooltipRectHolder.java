package com.clancheck.util;

public final class TooltipRectHolder {

    public static class TooltipRect {
        public final int x;
        public final int y;
        public final int width;
        public final int height;

        TooltipRect(int x, int y, int width, int height) {
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
        }
    }

    private static volatile TooltipRect lastRect;

    private TooltipRectHolder() {}

    public static void set(int x, int y, int width, int height) {
        lastRect = new TooltipRect(x, y, width, height);
    }

    public static TooltipRect getLastRect() {
        return lastRect;
    }

    public static void clear() {
        lastRect = null;
    }
}
