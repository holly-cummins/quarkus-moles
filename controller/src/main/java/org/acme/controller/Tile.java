package org.acme.controller;

public record Tile(int id, int x, int y, int width, int height) {

    /** This tile shrunk around its middle, to this percentage of its width and height; at least a pixel. */
    Tile shrunk(int percent) {
        if (percent >= 100) {
            return this;
        }
        int w = Math.max(1, Math.round(width * percent / 100f));
        int h = Math.max(1, Math.round(height * percent / 100f));
        return new Tile(id, x + (width - w) / 2, y + (height - h) / 2, w, h);
    }
}
