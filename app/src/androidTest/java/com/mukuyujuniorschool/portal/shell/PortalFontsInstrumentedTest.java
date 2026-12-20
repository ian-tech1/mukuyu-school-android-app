package com.mukuyujuniorschool.portal.shell;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Typeface;
import androidx.test.runner.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.InputStream;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Bundled Source Sans 3 / Source Serif 4 subsets load from assets
 * on API 23 and the OFL licence files ship alongside them.
 */
@RunWith(AndroidJUnit4.class)
public final class PortalFontsInstrumentedTest {
    private Context context() {
        return InstrumentationRegistry.getInstrumentation()
                .getTargetContext();
    }

    @Test public void bundledFontsLoad() throws Exception {
        String[] assets = {
                "fonts/source_sans_3_regular.ttf.b64",
                "fonts/source_sans_3_medium.ttf.b64",
                "fonts/source_sans_3_semibold.ttf.b64",
                "fonts/source_sans_3_bold.ttf.b64",
                "fonts/source_serif_4_semibold.ttf.b64",
                "fonts/source_serif_4_bold.ttf.b64",
        };
        for (String asset : assets) {
            InputStream in = context().getAssets().open(asset);
            assertTrue(asset, in.available() > 10000);
            in.close();
            Typeface typeface = Typeface.createFromAsset(
                    context().getAssets(), asset);
            assertNotNull(asset, typeface);
        }
        assertNotNull(PortalUi.sans(context(), 400));
        assertNotNull(PortalUi.sans(context(), 600));
        assertNotNull(PortalUi.serif(context(), 600));
        assertNotNull(PortalUi.serif(context(), 700));
    }

    @Test public void oflLicencesShipWithFonts() throws Exception {
        for (String asset : new String[]{
                "fonts/OFL-SourceSans3.txt",
                "fonts/OFL-SourceSerif4.txt"}) {
            InputStream in = context().getAssets().open(asset);
            byte[] buffer = new byte[4096];
            int read = in.read(buffer);
            in.close();
            assertTrue(asset, read > 1000);
            String text = new String(buffer, 0, read, "UTF-8");
            assertTrue(asset, text.contains("SIL Open Font License"));
        }
    }

    @Test public void backgroundMotionPreferenceRoundTrips() {
        Context context = context();
        ShellFlags.saveAnimatedBackground(context, false);
        assertTrue(!ShellFlags.fromContext(context).animatedBackground());
        ShellFlags.saveAnimatedBackground(context, true);
        assertTrue(ShellFlags.fromContext(context).animatedBackground());
    }
}
