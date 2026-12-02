package net.dusmp.phone;

import net.minecraft.client.gui.navigation.ScreenRectangle;

/** Coordinates within the handset's content area, below the status and call bands. */
record HomeLayout(int gridTop, int cellWidth, int tileHeight, ScreenRectangle photo, ScreenRectangle player) {
    static final int COLUMNS = 3, ROW_GAP = 2;

    static HomeLayout fit(int width, int height, int appCount) {
        int rows = Math.ceilDiv(appCount, COLUMNS);
        int cell = (width - 14) / COLUMNS;
        int bottom = height - 20;
        int reserved = Math.round(height * .43f);
        int tile = Math.clamp((bottom - reserved - ROW_GAP * (rows - 1)) / rows, 1, Math.min(46, cell));
        int grid = bottom - rows * tile - (rows - 1) * ROW_GAP;

        int left = 10, top = 31, gap = 4;
        int available = width - 2 * left;
        int leftColumn = (available - gap) * 62 / 100;
        int widgetHeight = Math.max(1, grid - top - gap);
        int photoWidth = Math.max(1, Math.min(leftColumn, widgetHeight * 4 / 3));
        int photoHeight = Math.max(1, photoWidth * 3 / 4);
        var photo = new ScreenRectangle(left + (leftColumn - photoWidth) / 2,
            top + (widgetHeight - photoHeight) / 2, photoWidth, photoHeight);
        var player = new ScreenRectangle(left + leftColumn + gap, top, available - leftColumn - gap, widgetHeight);
        return new HomeLayout(grid, cell, tile, photo, player);
    }

    int tileX(int index) { return 7 + index % COLUMNS * cellWidth; }
    int tileY(int index) { return gridTop + index / COLUMNS * (tileHeight + ROW_GAP); }
}
