package app.worldtv;

/** Pane indices stay tied to players even when a side stream takes the large slot. */
final class MultiLayout {
    /** The layouts' names, as the options pop-up lists them. */
    static final String SIDE = "Side by side", VERTICAL = "Vertical", GRID = "Grid", FOCUS = "Focus";

    private int main = -1;
    private int lastSide;
    private int splitLastTop;
    /** Two streams without a large one are one above the other, not side by side. Three and four are a grid either way. */
    private boolean stacked;

    boolean focus() { return main >= 0; }
    boolean stacked() { return stacked; }
    void stack(boolean on) { stacked = on; }

    /** The layouts to choose from: two streams can sit side by side or one above the other, more make a grid. */
    static String[] choices(int splitCount) {
        return splitCount == 2 ? new String[]{SIDE, VERTICAL, FOCUS} : new String[]{GRID, FOCUS};
    }

    /** The layout this many streams are shown in. */
    String name(int splitCount) {
        return focus() ? FOCUS : splitCount != 2 ? GRID : stacked ? VERTICAL : SIDE;
    }

    /**
     * Takes one of the choices; Focus makes the active stream the large one.
     *
     * @return false when the streams are in that layout already
     */
    boolean choose(String name, int splitCount, int active) {
        if (name.equals(name(splitCount))) return false;
        select(FOCUS.equals(name) ? active : -1);
        if (splitCount == 2 && !FOCUS.equals(name)) stacked = VERTICAL.equals(name);
        return true;
    }
    int largeSlot() { return main; }
    boolean isSide(int slot) { return focus() && slot != main; }

    void select(int largeSlot) {
        main = largeSlot;
        lastSide = 0;
        splitLastTop = 0;
    }

    void remove(int slot) {
        if (slot == main) select(0);
        else if (slot < main) main--;
        lastSide = 0;
    }

    private int sideSlot(int row) {
        return row < main ? row : row + 1;
    }

    int[][] rects(int rw, int rh, int splitCount) {
        if (focus()) {
            int[][] tiles = new int[splitCount][];
            int left = Math.round(rw * 0.72f);
            tiles[main] = new int[]{0, 0, left, rh};
            int rows = splitCount - 1;
            for (int row = 0; row < rows; row++) {
                int y = row * rh / rows;
                tiles[sideSlot(row)] = new int[]{left, y, rw - left, (row + 1) * rh / rows - y};
            }
            return tiles;
        }
        int halfW = rw / 2;
        int halfH = rh / 2;
        int[][] rects;
        if (splitCount == 2 && stacked) {
            rects = new int[][]{
                    {0, 0, rw, halfH},
                    {0, halfH, rw, rh - halfH},
            };
        } else if (splitCount == 2) {
            rects = new int[][]{
                    {0, 0, halfW, rh},
                    {halfW, 0, rw - halfW, rh},
            };
        } else if (splitCount == 3) {
            rects = new int[][]{
                    {0, 0, halfW, halfH},
                    {halfW, 0, rw - halfW, halfH},
                    {halfW / 2, halfH, halfW, rh - halfH},
            };
        } else {
            rects = new int[][]{
                    {0, 0, halfW, halfH},
                    {halfW, 0, rw - halfW, halfH},
                    {0, halfH, halfW, rh - halfH},
                    {halfW, halfH, rw - halfW, rh - halfH},
            };
        }
        return rects;
    }

    /** How high a 16:9 picture is in a pane: it keeps its shape, with black beside or above it. */
    private static float pictureHeight(int[] rect) {
        return Math.min(rect[2] * 9 / 16f, rect[3]);
    }

    /** How wide that picture is: what its captions are sized by, not the black beside it. */
    static int pictureWidth(int[] rect) {
        return Math.round(pictureHeight(rect) * 16 / 9f);
    }

    /** The video height worth decoding for a pane: a little over its size, less when three or four play at once. */
    static int videoHeight(int[] rect, int rootWidth, int splitCount) {
        int h = Math.round(pictureHeight(rect) * 1.35f);
        if (splitCount >= 3 && rect[2] < rootWidth * 0.6f) h = Math.min(h, 576);
        return Math.max(StreamOptions.MIN_HEIGHT, h);
    }

    int move(int splitCount, int cur, int dir) {
        if (focus()) {
            if (cur == main) return dir == 1 ? sideSlot(lastSide) : main;
            int row = cur < main ? cur : cur - 1;
            if (dir == 3) {
                lastSide = row;
                return main;
            }
            if (dir == 0 && row > 0) return sideSlot(row - 1);
            if (dir == 2 && row < splitCount - 2) return sideSlot(row + 1);
            return cur;
        }
        int next = cur;
        if (splitCount == 2) {
            // Side by side: ▶ and ◀. One above the other: ▼ and ▲.
            if (dir == (stacked ? 2 : 1)) next = 1;
            else if (dir == (stacked ? 0 : 3)) next = 0;
        } else if (splitCount == 3) {
            // Layout: 0 (top-left), 1 (top-right), 2 (bottom-center)
            if (cur == 0) {
                if (dir == 1) next = 1;
                else if (dir == 2) { splitLastTop = 0; next = 2; }
            } else if (cur == 1) {
                if (dir == 3) next = 0;
                else if (dir == 2) { splitLastTop = 1; next = 2; }
            } else {
                if (dir == 0) next = splitLastTop;
                else if (dir == 3) next = 0;
                else if (dir == 1) next = 1;
            }
        } else {
            // 2x2 grid: 0 (top-left), 1 (top-right), 2 (bottom-left), 3 (bottom-right)
            int row = cur / 2, col = cur % 2;
            if (dir == 0 && row == 1) row = 0;
            else if (dir == 2 && row == 0) row = 1;
            else if (dir == 3 && col == 1) col = 0;
            else if (dir == 1 && col == 0) col = 1;
            next = row * 2 + col;
        }
        return next;
    }
}
