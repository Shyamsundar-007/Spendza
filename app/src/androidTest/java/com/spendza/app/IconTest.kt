package com.spendza.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Inspects the launcher icon exactly as Android resolves it from the installed app. */
@RunWith(AndroidJUnit4::class)
class IconTest {
    private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val s = 432

    private fun render(d: Drawable, base: Bitmap? = null): Bitmap {
        val b = base ?: Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, s, s); d.draw(Canvas(b)); return b
    }

    private fun nearWhite(c: Int) = Color.red(c) > 215 && Color.green(c) > 215 && Color.blue(c) > 215
    private fun inOuterRing(x: Int, y: Int) = minOf(x, y, s - 1 - x, s - 1 - y) < 0.12 * s

    @Test fun launcherIconIsAnAdaptiveTealIconWithNoWhiteTile() {
        val icon = ctx.packageManager.getApplicationIcon(ctx.packageName)
        assertTrue("launcher icon must be adaptive, was " + icon.javaClass.name, icon is AdaptiveIconDrawable)
        val ad = icon as AdaptiveIconDrawable

        val bg = render(ad.background)
        for (x in listOf(0, s / 2, s - 1)) for (y in listOf(0, s / 2, s - 1)) {
            val p = bg.getPixel(x, y)
            assertEquals("background must be opaque at $x,$y", 255, Color.alpha(p))
            assertFalse("background must not be white at $x,$y", nearWhite(p))
            assertTrue("background must be teal/green at $x,$y", Color.green(p) > Color.red(p) && Color.red(p) < 140)
        }

        val fg = render(ad.foreground)
        var opaqueInRing = 0
        for (x in 0 until s) for (y in 0 until s) if (inOuterRing(x, y) && Color.alpha(fg.getPixel(x, y)) != 0) opaqueInRing++
        assertEquals("foreground must be transparent around the logo", 0, opaqueInRing)
        var logoPixels = 0
        for (x in 0 until s step 3) for (y in 0 until s step 3) if (Color.alpha(fg.getPixel(x, y)) > 200) logoPixels++
        assertTrue("the logo must be present in the foreground", logoPixels > 1_500)

        val comp = render(ad.foreground, render(ad.background))
        var whiteInRing = 0
        for (x in 0 until s) for (y in 0 until s) if (inOuterRing(x, y) && nearWhite(comp.getPixel(x, y))) whiteInRing++
        assertEquals("no white square or border around the logo", 0, whiteInRing)
    }

    @Test fun roundLauncherIconIsAdaptiveToo() {
        val id = ctx.applicationInfo.icon
        assertTrue("an icon resource must be set", id != 0)
        val round = ctx.getDrawable(android.R.drawable.sym_def_app_icon) // keeps the API surface honest on all images
        assertNotNull(round)
        val roundRes = ctx.resources.getIdentifier("ic_launcher_round", "mipmap", ctx.packageName)
        assertTrue("ic_launcher_round must exist", roundRes != 0)
        assertTrue("round icon must be adaptive", ctx.getDrawable(roundRes) is AdaptiveIconDrawable)
    }
}
