package app.papertrail.journal

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.TextView
import app.papertrail.journal.data.*
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28])
@LooperMode(LooperMode.Mode.PAUSED)
class PrivacyActivityRuntimeTest {
    private val app get()=RuntimeEnvironment.getApplication()
    @Before fun setup() {
        app.deleteDatabase("papertrail.db")
        app.getSharedPreferences("privacy",Context.MODE_PRIVATE).edit().clear().commit()
    }
    private fun texts(view:View):List<String> = (if(view is TextView) listOf(view.text.toString()) else emptyList()) +
        if(view is ViewGroup) (0 until view.childCount).flatMap { texts(view.getChildAt(it)) } else emptyList()
    private fun visible(activity:MainActivity)=texts(activity.findViewById(android.R.id.content))
    private fun enablePref() { app.getSharedPreferences("privacy",Context.MODE_PRIVATE).edit().putBoolean("biometric_lock_enabled",true).commit() }
    @Test fun coldLaunchAndSavedEditorStayPrivate() {
        val entry=JournalPage("secret","2026-10-20","Private title","Private body",emptyList(),1,1)
        JournalRepository(app).use { it.savePage(entry) }
        enablePref()
        val state=Bundle().apply { putString("page",entry.id) }
        val controller=Robolectric.buildActivity(MainActivity::class.java).create(state).start().resume().visible()
        try {
            assertTrue(visible(controller.get()).contains("Unlock journal"))
            assertFalse(visible(controller.get()).contains("Private title"))
            assertTrue(controller.get().window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
            controller.recreate()
            assertTrue(visible(controller.get()).contains("Unlock journal"))
            assertFalse(visible(controller.get()).contains("Private body"))
        } finally { controller.pause().stop().destroy() }
    }
    @Test fun backgroundHidesContentAndCancelsDialog() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity=controller.get()
        val fake=object:AppLock.Authenticator {
            override fun unavailableReason():String?=null
            override fun authenticate(title:String,callback:(AppLock.Result)->Unit):CancellationSignal { callback(AppLock.Result(true)); return CancellationSignal() }
        }
        val lock=AppLock(activity,fake); lock.enable { _,_-> }
        MainActivity::class.java.getDeclaredField("appLock").apply { isAccessible=true }.set(activity,lock)
        controller.pause()
        assertTrue(lock.isLocked)
        assertTrue(visible(activity).contains("Unlock journal"))
        controller.stop().destroy()
    }
    @Test fun filePickerResultIsDeferredWhileLocked() {
        enablePref()
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val method=MainActivity::class.java.getDeclaredMethod("onActivityResult",Int::class.javaPrimitiveType,Int::class.javaPrimitiveType,Intent::class.java).apply { isAccessible=true }
            method.invoke(controller.get(),102,-1,Intent().setData(Uri.parse("content://example/backup")))
            val pending=MainActivity::class.java.getDeclaredField("pendingResult").apply { isAccessible=true }.get(controller.get())
            assertNotNull(pending)
            assertTrue(visible(controller.get()).contains("Unlock journal"))
        } finally { controller.pause().stop().destroy() }
    }
    @Test fun multipleSameDayEntriesPersistWithoutSchemaChange() {
        JournalRepository(app).use { repo ->
            repo.savePage(JournalPage("one","2026-10-20","First","One",emptyList(),1,1))
            repo.savePage(JournalPage("two","2026-10-20","Second","Two",emptyList(),2,2))
        }
        JournalRepository(app).use { repo ->
            assertEquals(setOf("one","two"),repo.listPages("2026-10-20").map { it.id }.toSet())
            val decoded=JournalBackup.decode(JournalBackup.encode(repo.listPages()).byteInputStream())
            assertEquals(2,decoded.size)
        }
    }
}
