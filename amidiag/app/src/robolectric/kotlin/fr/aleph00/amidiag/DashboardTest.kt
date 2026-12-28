package fr.aleph00.amidiag

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import fr.aleph00.amidiag.can.*
import fr.aleph00.amidiag.capture.CaptureState
import fr.aleph00.amidiag.capture.CellPair
import fr.aleph00.amidiag.capture.LiveData
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowAlertDialog
import java.io.File
import kotlin.test.*

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w320dp-h568dp-port-mdpi")
class DashboardTest {
    private fun View.labels(): Sequence<TextView> = sequence {
        if (this@labels is TextView) yield(this@labels)
        if (this@labels is ViewGroup) for (i in 0 until childCount) yieldAll(getChildAt(i).labels())
    }
    private fun View.label(part: String) = labels().first { part in it.text }

    private fun View.snapshot(name: String) {
        measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(568, View.MeasureSpec.EXACTLY))
        layout(0, 0, 320, 568)
        val image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        draw(Canvas(image))
        val dir = File("build/dashboard").apply { mkdirs() }
        dir.resolve("$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        image.recycle()
    }

    private fun sample(low: Int = 269, power: Double = 200.0): LiveData {
        val now = SystemClock.elapsedRealtimeNanos()
        val bms = Battery(List(12) { Channel(if (it == 11) 8815 else 9240 + 8 * it, now) },
            List(8) { Channel(5010 + 35 * it, now) })
        return LiveData(Observation(Traction(power, 34.0, 22), now), Observation(Motion(30001.2, 32), now),
            Observation(CellVoltageCandidate(low), now), now, bms, Observation(ChargerCandidate(105, 234), now),
            Observation(TemperatureCandidates(12, 14), now), Observation(ChargeRemainingCandidate(65535,75), now),
            CellPair(low, maxOf(289, low + 5), 12, 6), 95.0)
    }

    @Test fun smallScreenAndNavigation() {
        Robolectric.buildActivity(MainActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            val root = activity.window.decorView
            root.snapshot("disconnected")
            assertTrue(root.label("Vmin candidate").isShown)
            val data = CaptureState("Simulation 5XX", data = sample())
            activity.render(data, false, true)
            root.snapshot("drive")
            val power = root.label("Traction")
            val location = IntArray(2)
            power.getLocationOnScreen(location)
            assertTrue(location[1] + power.height <= 520)
            assertTrue(root.label("2,69 V").isShown)
            assertTrue(root.label("4 km").isShown)
            assertTrue(root.label("Diagnostic").performClick())
            activity.render(data, false, true)
            root.snapshot("diagnostic")
            assertTrue(root.label("12 groupes").isShown)
            assertTrue(root.label("Δ 200 mV").isShown)
            assertFalse(root.label("Vmin candidate").isShown)
            root.label("⚙").performClick()
            val settings = ShadowAlertDialog.getLatestAlertDialog()
            val form = settings.window!!.decorView
            assertTrue(form.label("Autonomie").performClick())
            assertTrue(form.label("Capacité").isShown)
            settings.dismiss()
            assertTrue(root.label("12 groupes").isShown)
            root.label("Conduite").performClick()
            activity.render(data.copy(data = sample(282, -30.0)), false, true)
            assertTrue(root.label("Zone orange").isShown)
            assertTrue(root.label("Récupération").isShown)
            activity.render(data.copy(data = sample(341)), false, true)
            assertTrue(root.label("Zone verte").isShown)
            activity.render(data, true, true)
            assertTrue(root.label("58X exclut").isShown)
            activity.render(null, false, false)
            assertTrue(root.label("— V").isShown)
        }
    }

    @Test fun pasteHostPinRequiresConfirmationEvenAfterCameraDenial() {
        Robolectric.buildActivity(ArchiveSettings::class.java).setup().use {
            val activity = it.get()
            val root = activity.window.decorView
            val clipboard = activity.getSystemService(android.content.ClipboardManager::class.java)
            val proposed = fingerprint("test".toByteArray())
            fun paste(text: String) {
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("test", text))
                root.label("Coller et examiner").performClick()
            }
            activity.onRequestPermissionsResult(51, arrayOf(android.Manifest.permission.CAMERA),
                intArrayOf(android.content.pm.PackageManager.PERMISSION_DENIED))
            paste("invalid")
            val field = root.labels().filterIsInstance<android.widget.EditText>().last()
            assertTrue(field.text.isEmpty())
            paste(proposed)
            ShadowAlertDialog.getLatestAlertDialog().getButton(-2).performClick()
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            assertTrue(field.text.isEmpty())
            paste(proposed)
            ShadowAlertDialog.getLatestAlertDialog().getButton(-1).performClick()
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            assertEquals(proposed, field.text.toString())
            root.label("Clé d’hôte RSA").performClick()
            assertTrue(field.text.isEmpty())
            assertFalse(ArchiveStore(activity).enabled)
        }
    }

    @Test fun migrationAndOpeningSettings() {
        val app = RuntimeEnvironment.getApplication()
        app.getSharedPreferences("dashboard", Context.MODE_PRIVATE).edit().putString("scale", "2,50|2,80|2,91|4,20").commit()
        Robolectric.buildActivity(MainActivity::class.java).setup().use {
            assertTrue(it.get().window.decorView.label("2,91").isShown)
        }
        val storage = Storage(app)
        assertEquals(0, storage.autoDays)
        assertFalse(SyncStore(app).blocksCleanup())
        storage.automatic(15)
        assertEquals(15, storage.autoDays)
        val generation = storage.generation
        storage.automatic(0)
        assertNotEquals(generation, storage.generation)
        assertEquals(0, storage.autoDays)
        Robolectric.buildActivity(ArchiveSettings::class.java).setup().use {
            assertTrue(it.get().window.decorView.label("Scanner le QR").isShown)
        }
        Robolectric.buildActivity(MqttSettings::class.java).setup().use {
            assertTrue(it.get().window.decorView.label("Domoticz").isShown)
        }
        Robolectric.buildActivity(StorageSettings::class.java).setup().use {
            assertTrue(it.get().window.decorView.label("Stockage du téléphone").isShown)
        }
    }
}
