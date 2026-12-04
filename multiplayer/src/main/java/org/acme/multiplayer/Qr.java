package org.acme.multiplayer;

import io.quarkiverse.barcode.zxing.ZebraCrossing;

/** QR codes, made with ZXing. */
final class Qr {

    private Qr() {
    }

    /** A PNG of the code, one pixel per module plus its quiet zone, for the mole to scale up. */
    static byte[] png(String text) {
        return ZebraCrossing.barcodetoPng(ZebraCrossing.qrCode(text, 0, 0));
    }
}
