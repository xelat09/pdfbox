package org.apache.pdfbox.rendering;

import java.awt.geom.AffineTransform;
import java.io.IOException;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImage;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;

/**
 * PageDrawer variant with conservative subsampling for large external images to cap memory.
 * Only adjusts subsampling factor; all rendering logic stays in PageDrawer.
 */
public class SafePageDrawer extends PageDrawer {

    private static final Log LOG = LogFactory.getLog(SafePageDrawer.class);

    // Server‑oriented conservative caps
    private static final long MAX_PIXELS = 12_000_000L; // ~100MB ARGB worst case
    private static final int BASE_MAX_DIM = 2339;        // longest side target --> 200DPI A4
    private static final int MAX_SUBSAMPLING = 8;        // PDFBox hard upper bound

    public SafePageDrawer(PageDrawerParameters params) throws IOException {
        super(params);
    }

    @Override
    protected int getSubsampling(PDImage pdImage, AffineTransform at) {
        int base = super.getSubsampling(pdImage, at);
        if (!(pdImage instanceof PDImageXObject)) {
            return base; // inline / stencil / masks unchanged
        }

        final int w = pdImage.getWidth();
        final int h = pdImage.getHeight();
        if (w <= 0 || h <= 0) return base;

        final long area = (long) w * (long) h;
        final int maxSide = Math.max(w, h);

        // Already within both limits → keep superclass decision.
        if (area <= MAX_PIXELS && maxSide <= BASE_MAX_DIM) {
            return base;
        }

        // Required factor to bring total pixels under cap (sqrt because pixels scale quadratically).
        final int needForPixels = (area > MAX_PIXELS)
                ? (int) Math.ceil(Math.sqrt(area / (double) MAX_PIXELS))
                : 1;

        // Required factor to bring longest side under dimension cap.
        final int needForDim = (maxSide > BASE_MAX_DIM)
                ? (int) Math.ceil(maxSide / (double) BASE_MAX_DIM)
                : 1;

        // Take the maximum of all requirements.
        int target = Math.max(base, Math.max(needForPixels, needForDim));

        // Clamp to library max and image extents.
        if (target > MAX_SUBSAMPLING) target = MAX_SUBSAMPLING;
        if (target > w) target = w;
        if (target > h) target = h;

        if (target == base) {
            return base; // no change → skip logging
        }

        // Resulting decoded dimensions after subsampling.
        int decodedW = Math.max(1, w / target);
        int decodedH = Math.max(1, h / target);

        LOG.info("SafePageDrawer subsampling " + base + " -> " + target +
                " (orig=" + w + "x" + h +
                ", decoded≈" + decodedW + "x" + decodedH +
                ", maxDim=" + BASE_MAX_DIM +
                ", maxPixels=" + MAX_PIXELS + ")");

        return target;
    }
}
