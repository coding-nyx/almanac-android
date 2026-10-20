package app.papertrail.journal

import android.app.AlertDialog
import android.os.Looper
import org.robolectric.Shadows.shadowOf
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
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
import org.robolectric.shadows.ShadowAlertDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28])
@LooperMode(LooperMode.Mode.PAUSED)
class TranscriptionRuntimeTest {
    private val strokes=listOf(InkStroke(listOf(InkPoint(10f,10f,.5f),InkPoint(20f,20f,.5f)),0,2f))
    private val entry=JournalPage("ink","2026-10-20","Ink","Typed separately",strokes,1,1)
    @Before fun clean() { RuntimeEnvironment.getApplication().apply { deleteDatabase("papertrail.db"); getSharedPreferences("ink_recognition",0).edit().clear().commit(); getSharedPreferences("app_lock",0).edit().clear().commit() } }
    private fun views(v:View):List<View> = listOf(v)+if(v is ViewGroup) (0 until v.childCount).flatMap { views(v.getChildAt(it)) } else emptyList()
    private fun click(a:MainActivity,text:String) { views(a.findViewById(android.R.id.content)).filterIsInstance<Button>().single { it.text==text }.performClick() }
    private fun open(a:MainActivity) { MainActivity::class.java.getDeclaredMethod("showEditor",JournalPage::class.java).apply { isAccessible=true }.invoke(a,entry); click(a,"Pen & paper") }
    private fun current(a:MainActivity)=MainActivity::class.java.getDeclaredField("page").apply { isAccessible=true }.get(a) as JournalPage
    private class Fake:InkTranscriber {
        var downloaded=true; var downloads=0; var calls=0; var closed=false
        var result:((Result<String>)->Unit)?=null
        override fun available(callback:(Result<Boolean>)->Unit) { callback(Result.success(downloaded)) }
        override fun download(callback:(Result<Unit>)->Unit) { downloads++; callback(Result.success(Unit)) }
        override fun recognize(strokes:List<InkStroke>,callback:(Result<String>)->Unit) { calls++; result=callback }
        override fun close() { closed=true }
    }
    @Test fun noSdkUntilExplicitConsentAndDownloadThenRecognize() {
        val c=Robolectric.buildActivity(MainActivity::class.java).setup(); val a=c.get(); val fake=Fake().apply { downloaded=false }; var created=0
        a.transcriberFactory={ created++; fake }; open(a)
        click(a,"Transcribe"); assertEquals(0,created)
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_NEGATIVE).performClick(); shadowOf(Looper.getMainLooper()).idle(); assertEquals(0,created)
        click(a,"Transcribe"); ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick(); shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1,created); assertEquals(1,fake.downloads); assertEquals(1,fake.calls)
        fake.result!!(Result.success("Hello world")); assertEquals("Hello world",current(a).transcript?.text); assertEquals(entry.text,current(a).text); assertEquals(strokes,current(a).strokes)
        c.pause().stop().destroy(); assertTrue(fake.closed)
    }
    @Test fun pausedActivityDiscardsLateRecognition() {
        val c=Robolectric.buildActivity(MainActivity::class.java).setup(); val a=c.get(); val fake=Fake(); a.transcriberFactory={fake}; open(a)
        a.getSharedPreferences("ink_recognition",0).edit().putBoolean("consent",true).commit()
        click(a,"Transcribe"); c.pause(); fake.result!!(Result.success("late")); assertNull(current(a).transcript); c.stop().destroy()
    }
    @Test fun newerManualTranscriptCannotBeOverwrittenByPendingResult() {
        val c=Robolectric.buildActivity(MainActivity::class.java).setup(); val a=c.get(); val fake=Fake(); a.transcriberFactory={fake}; open(a)
        a.getSharedPreferences("ink_recognition",0).edit().putBoolean("consent",true).commit()
        click(a,"Transcribe"); click(a,"View transcript")
        val dialog=ShadowAlertDialog.getLatestAlertDialog(); views(dialog.window!!.decorView).filterIsInstance<EditText>().single().setText("My correction")
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); shadowOf(Looper.getMainLooper()).idle(); fake.result!!(Result.success("late")); assertEquals("My correction",current(a).transcript?.text)
        c.pause().stop().destroy()
    }
    @Test fun changedInkMarksResultStaleWithoutReplacingStrokes() {
        val c=Robolectric.buildActivity(MainActivity::class.java).setup(); val a=c.get(); val fake=Fake(); a.transcriberFactory={fake}; open(a)
        a.getSharedPreferences("ink_recognition",0).edit().putBoolean("consent",true).commit(); click(a,"Transcribe")
        val newer=entry.copy(strokes=strokes+strokes)
        MainActivity::class.java.getDeclaredField("page").apply { isAccessible=true }.set(a,newer)
        fake.result!!(Result.success("old ink")); assertTrue(current(a).transcript!!.isStale(current(a).strokes)); assertEquals(newer.strokes,current(a).strokes)
        c.pause().stop().destroy()
    }
    @Test fun failureDoesNotInventTranscript() {
        val c=Robolectric.buildActivity(MainActivity::class.java).setup(); val a=c.get(); val fake=Fake(); a.transcriberFactory={fake}; open(a)
        a.getSharedPreferences("ink_recognition",0).edit().putBoolean("consent",true).commit(); click(a,"Transcribe"); fake.result!!(Result.failure(Exception("Model unavailable"))); assertNull(current(a).transcript); c.pause().stop().destroy()
    }
}
