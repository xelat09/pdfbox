package org.apache.pdfbox.rendering;

import java.awt.geom.AffineTransform;
import java.io.IOException;
import java.util.List;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.graphics.image.PDImage;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;

/**
 * PageDrawer variant with conservative subsampling for large external images to cap memory.
 * Only adjusts subsampling factor; all rendering logic stays in PageDrawer.
 */
public class SafePageDrawer extends PageDrawer {

    private static final Log LOG = LogFactory.getLog(SafePageDrawer.class);

    // Server‑oriented conservative caps
    private static final long MAX_PIXELS = 12_000_000L; // ≈46MB ARGB worst case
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

        final int needForPixels = (area > MAX_PIXELS)
                ? (int) Math.ceil(Math.sqrt(area / (double) MAX_PIXELS))
                : 1;

        final int needForDim = (maxSide > BASE_MAX_DIM)
                ? (int) Math.ceil(maxSide / (double) BASE_MAX_DIM)
                : 1;

        int target = Math.max(base, Math.max(needForPixels, needForDim));

        // Clamp to library max and image extents.
        if (target > MAX_SUBSAMPLING) target = MAX_SUBSAMPLING;
        if (target > w) target = w;
        if (target > h) target = h;

        if (target == base) {
            return base; // no change
        }

        // JPEG2000 (JPX) benefits from power-of-two factors.
        if ((target==3 || target==5 || target==7) && isJPX(pdImage)) {
            if (target == 3) target = 4;
            else target = 8;
        }

        // Recompute decoded dimensions after possible JPX adjustment.
        int decodedW = Math.max(1, w / target);
        int decodedH = Math.max(1, h / target);

        if(target>1) {
            LOG.info("SafePageDrawer subsampling " + base + " -> " + target +
                    " (orig=" + w + "x" + h +
                    ", decoded≈" + decodedW + "x" + decodedH +
                    ", maxDim=" + BASE_MAX_DIM +
                    ", maxPixels=" + MAX_PIXELS  + ")");
        }

        return target;
    }

    private boolean isJPX(PDImage image) {
        if (!(image instanceof PDImageXObject)) return false;
        List<COSName> filters = ((PDImageXObject) image).getStream().getFilters();
        if (filters == null) return false;
        for (COSName f : filters) {
            if (COSName.JPX_DECODE.equals(f)) return true;
        }
        return false;
    }
}
