package app.papertrail.journal

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.content.Context
import android.widget.*
import app.papertrail.journal.data.*
import app.papertrail.journal.ui.InkView
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private var transcriptionGeneration = 0
    private var transcriptionRunning = false
    private var transcriber: InkTranscriber? = null
    internal var transcriberFactory: (Context) -> InkTranscriber = { LocalInkTranscriber(it) }
    private lateinit var appLock: AppLock
    private val openDialogs=mutableListOf<android.app.Dialog>()
    private var pendingResult: Triple<Int,Int,Intent?>? = null
    private var darkMode = false
    private var palette = Appearance.palette(false)
    private val cream get() = palette.background
    private val green get() = palette.accent
    private val dark get() = palette.text
    private val muted get() = palette.muted
    private var drawingTab = false
    private lateinit var repository: JournalRepository
    private lateinit var root: LinearLayout
    private var selected = LocalDate.now()
    private var month = YearMonth.now()
    private var page: JournalPage? = null
    private var backupDate: String? = null
    private var journalFormat = "agnes"
    private var journalPart = 0
    private var dirty = false
    private var status: TextView? = null
    private var ink: InkView? = null
    private var busy: Boolean
        get() = transferBusy
        set(value) { transferBusy=value }
    private val handler = Handler(Looper.getMainLooper())
    private val io get() = sharedIo
    companion object { private val sharedIo = Executors.newSingleThreadExecutor(); @Volatile private var transferBusy=false }
    private val saveTask = Runnable { saveAsync() }
    private data class EditorDraft(val page: JournalPage, val dirty: Boolean)
    override fun onRetainNonConfigurationInstance(): Any? = page?.let { EditorDraft(it, dirty) }
    private val prettyDate = DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy")

    override fun onCreate(savedInstanceState: Bundle?) {
        darkMode = Appearance.isDark(this)
        palette = Appearance.palette(darkMode)
        setTheme(if(darkMode) R.style.AppThemeDark else R.style.AppTheme)
        super.onCreate(savedInstanceState)
        appLock=AppLock(this)
        updateSecureWindow()
        window.statusBarColor = cream
        window.navigationBarColor = if(!darkMode && android.os.Build.VERSION.SDK_INT < 27) green else cream
        var flags = window.decorView.systemUiVisibility
        flags = if(darkMode) flags and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv() else flags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        if(android.os.Build.VERSION.SDK_INT >= 27) flags = if(darkMode) flags and View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR.inv() else flags or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        window.decorView.systemUiVisibility = flags
        drawingTab=savedInstanceState?.getBoolean("drawingTab") ?: false
        repository = JournalRepository(this)
        backupDate=savedInstanceState?.getString("backupDate")
        journalFormat=savedInstanceState?.getString("journalFormat") ?: "agnes"
        journalPart=savedInstanceState?.getInt("journalPart") ?: 0
        if(savedInstanceState?.containsKey("pendingCode")==true) pendingResult=Triple(savedInstanceState.getInt("pendingCode"),savedInstanceState.getInt("pendingStatus"),savedInstanceState.getParcelable("pendingIntent"))
        selected = runCatching { LocalDate.parse(savedInstanceState?.getString("date")) }.getOrDefault(LocalDate.now())
        month = runCatching { YearMonth.parse(savedInstanceState?.getString("month")) }.getOrDefault(YearMonth.from(selected))
        val id = savedInstanceState?.getString("page")
        val draft = lastNonConfigurationInstance as? EditorDraft
        val restored = draft?.page ?: id?.let { repository.getPage(it) }
        if (restored != null) { showEditor(restored); if (draft?.dirty == true) changed() } else showHome()
    }
    override fun onSaveInstanceState(outState: Bundle) {
        saveCurrent()
        outState.putString("date",selected.toString()); outState.putString("month",month.toString())
        outState.putString("page",page?.id)
        outState.putString("backupDate",backupDate)
        outState.putString("journalFormat",journalFormat); outState.putInt("journalPart",journalPart)
        outState.putBoolean("drawingTab",drawingTab)
        pendingResult?.let { outState.putInt("pendingCode",it.first); outState.putInt("pendingStatus",it.second); outState.putParcelable("pendingIntent",it.third) }
        super.onSaveInstanceState(outState)
    }
    private val transferRefresh = object: Runnable {
        override fun run() {
            if(busy) handler.postDelayed(this,300) else if(page==null && !isDestroyed) showHome()
        }
    }
    override fun onResume() { super.onResume(); CheckInReminders.reschedule(this); if(appLock.isLocked) showLockScreen() else if(busy) handler.post(transferRefresh) }
    override fun onPause() { transcriptionGeneration++; transcriptionRunning=false; handler.removeCallbacks(transferRefresh); saveCurrent(); appLock.lock(); if(appLock.enabled) { openDialogs.toList().forEach { it.dismiss() }; openDialogs.clear(); showLockScreen() }; super.onPause() }
    override fun onDestroy() { transcriptionGeneration++; transcriber?.close(); transcriber=null; appLock.cancelAuthentication(); openDialogs.toList().forEach { it.dismiss() }; openDialogs.clear(); handler.removeCallbacks(saveTask); io.execute { repository.close() }; super.onDestroy() }
    @Deprecated("Native back navigation")
    override fun onBackPressed() { if (busy) return; if(appLock.isLocked) { super.onBackPressed(); return }; if (page != null) { if (saveCurrent()) showHome() } else super.onBackPressed() }

    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    private fun shell(): LinearLayout {
        transcriptionGeneration++; transcriptionRunning=false
        status = null; ink = null
        root = LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setBackgroundColor(cream); setPadding(dp(20),dp(12),dp(20),0) }
        root.setOnApplyWindowInsetsListener { view, insets ->
            view.setPadding(dp(20),insets.systemWindowInsetTop+dp(12),dp(20),insets.systemWindowInsetBottom)
            insets
        }
        setContentView(root)
        root.requestApplyInsets()
        return root
    }
    private fun label(value:String, size:Float=16f, color:Int=dark, bold:Boolean=false) = TextView(this).apply {
        text=value; textSize=size; setTextColor(color); if(bold) setTypeface(typeface,Typeface.BOLD)
    }
    private fun button(value:String, primary:Boolean=false, action:()->Unit) = Button(this).apply {
        text=value; isAllCaps=false; textSize=14f; minHeight=dp(48); minimumHeight=dp(48)
        setTextColor(if(primary) palette.onAccent else green)
        background=shape(if(primary) green else Color.TRANSPARENT,12)
        setOnClickListener { if(!busy && !appLock.isLocked) action() }
        setPadding(dp(12),0,dp(12),0)
    }
    private fun shape(color:Int,radius:Int=16) = GradientDrawable().apply { setColor(color); cornerRadius=dp(radius).toFloat() }
    private fun row()=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL }
    private fun LinearLayout.weight(view:View,weight:Float=1f) { addView(view,LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,weight)) }
    private fun gap(parent:LinearLayout,n:Int=12) { parent.addView(View(this),LinearLayout.LayoutParams(1,dp(n))) }
    private fun message(text:String) { Toast.makeText(this,text,Toast.LENGTH_LONG).show() }
    private fun error(title:String, e:Exception) { AlertDialog.Builder(this).setTitle(title).setMessage(e.message ?: "Please try again. Your existing journal has not been replaced.").setPositiveButton("OK",null).showTracked() }

    private fun showHome() {
        if(appLock.isLocked) { showLockScreen(); return }
        page=null; dirty=false
        shell()
        val heading=row(); heading.weight(label("Papertrail",30f,bold=true)); heading.addView(button("Settings") { settingsMenu() }); root.addView(heading)
        val subtitle=row(); subtitle.weight(label("Small moments, beautifully kept.",13f,muted)); subtitle.addView(button("Theme") { appearanceMenu() }); root.addView(subtitle); gap(root,16)
        val homeScroll=ScrollView(this).apply { isFillViewport=true; clipToPadding=false }
        val body=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
        homeScroll.addView(body); root.addView(homeScroll,LinearLayout.LayoutParams(-1,0,1f))
        val nav=row(); nav.addView(button("‹") { month=month.minusMonths(1); showHome() }.apply { contentDescription="Previous month" })
        nav.weight(label(month.format(DateTimeFormatter.ofPattern("MMMM yyyy")),20f,bold=true).apply { gravity=Gravity.CENTER })
        nav.addView(button("›") { month=month.plusMonths(1); showHome() }.apply { contentDescription="Next month" }); body.addView(nav)
        val dates=repository.listDates().toSet()
        val calendarScroll=HorizontalScrollView(this).apply { isFillViewport=true }
        val calendarGrid=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; minimumWidth=dp(336) }
        calendarScroll.addView(calendarGrid,ViewGroup.LayoutParams(-1,-2)); body.addView(calendarScroll)
        val weekday=row(); listOf("M","T","W","T","F","S","S").forEach { weekday.weight(label(it,12f,muted,true).apply { gravity=Gravity.CENTER }) }; calendarGrid.addView(weekday)
        val startOffset=month.atDay(1).dayOfWeek.value-1
        val count=month.lengthOfMonth()
        for (week in 0 until (startOffset+count+6)/7) {
            val days=row()
            for (column in 0..6) {
                val day=week*7+column-startOffset+1
                if(day !in 1..count) days.weight(label("")) else {
                    val date=month.atDay(day)
                    val has=dates.contains(date.toString())
                    days.weight(button("$day${if(has) " ·" else ""}",date==selected) { selected=date; showHome() }.apply {
                        textSize=14f; setPadding(0,0,0,0)
                        contentDescription="${date.format(prettyDate)}${if(has) ", has journal pages" else ""}"
                    })
                }
            }
            calendarGrid.addView(days)
        }
        gap(body,8)
        val dayHead=row(); dayHead.weight(label(selected.format(DateTimeFormatter.ofPattern("MMM d · EEEE")),18f,bold=true))
        dayHead.addView(button("Today") { selected=LocalDate.now(); month=YearMonth.from(selected); showHome() }); body.addView(dayHead)
        body.addView(button("+  New entry",true) { newPage() },LinearLayout.LayoutParams(-1,dp(50)))
        gap(body)
        val cards=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }; body.addView(cards)
        val pages=repository.listPages(selected.toString())
        cards.addView(label("${pages.size} ${if(pages.size==1) "entry" else "entries"} · add as many moments as you like",12f,muted)); gap(cards,12)
        if(pages.isEmpty()) { gap(cards,24); cards.addView(label("Your day, in your own words.",20f,bold=true)); gap(cards,8); cards.addView(label("Add an entry to type a thought, sketch a moment, or write with your stylus.",16f,muted)) }
        pages.forEach { item ->
            val card=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(16),dp(14),dp(16),dp(14)); background=shape(palette.surface); isClickable=true; isFocusable=true; setOnClickListener { if(!busy) showEditor(item) } }
            card.addView(label(item.title.ifBlank { "Untitled entry" },18f,bold=true))
            gap(card,6)
            card.addView(label(item.text.ifBlank { if(item.strokes.isNotEmpty()) "Handwritten memories" else "A fresh entry" }.take(120),14f,muted).apply { maxLines=2 })
            gap(card,8); card.addView(label("${java.time.Instant.ofEpochMilli(item.createdAt).atZone(java.time.ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("h:mm a"))}  ·  ${if(item.strokes.isEmpty()) "Text" else "Ink + text"}  ·  Open entry →",12f,green))
            cards.addView(card,LinearLayout.LayoutParams(-1,-2)); gap(cards,10)
        }
        body.addView(label("ON THIS DEVICE ONLY  ·  ${dates.size} days journaled",11f,muted).apply { gravity=Gravity.CENTER; setPadding(0,dp(8),0,dp(8)) })
    }
    private fun newPage() {
        val now=System.currentTimeMillis()
        val fresh=JournalPage(UUID.randomUUID().toString(),selected.toString(),"","",emptyList(),now,now)
        try { repository.savePage(fresh); showEditor(fresh) } catch(e:Exception) { error("Could not create page",e) }
    }
    private fun showEditor(item:JournalPage) {
        if(appLock.isLocked) { page=item; showLockScreen(); return }
        page=item; dirty=false; shell()
        val top=row(); top.addView(button("‹ Back") { if(saveCurrent()) showHome() }); top.weight(label("")); top.addView(button("Theme") { appearanceMenu() }); top.addView(button("More") { pageMenu() }); root.addView(top)
        root.addView(label(LocalDate.parse(item.date).format(prettyDate),13f,green,true)); gap(root,8)
        val title=EditText(this).apply { hint="A title for this moment"; setText(item.title); textSize=24f; setTextColor(dark); setHintTextColor(muted); setSingleLine(); background=null; setPadding(0,dp(8),0,dp(8)); filters=arrayOf(android.text.InputFilter.LengthFilter(10000)) }
        root.addView(title,LinearLayout.LayoutParams(-1,-2))
        status=label("Saved on this device",12f,muted); root.addView(status)
        gap(root,12)
        val tabs=row(); val content=FrameLayout(this)
        var drawing=false
        fun showTab(draw:Boolean) {
            drawing=draw; drawingTab=draw; content.removeAllViews()
            if(draw) {
                (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(title.windowToken,0)
                title.clearFocus()
                val panel=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
                val controls=HorizontalScrollView(this); val tools=row()
                val canvas=InkView(this).apply { darkPaper=darkMode; setStrokes(page!!.strokes); onStrokesChanged={ strokes -> page=page?.copy(strokes=strokes); changed() } }
                ink=canvas
                tools.addView(button("Transcribe") { requestTranscription() }); tools.addView(button("View transcript") { transcriptDialog() })
                tools.addView(button("Undo") { canvas.undo() }); tools.addView(button("Redo") { canvas.redo() })
                tools.addView(button("Eraser") { canvas.eraser=!canvas.eraser; (tools.getChildAt(4) as Button).text=if(canvas.eraser) "Eraser on" else "Eraser" })
                tools.addView(button("Color") { AlertDialog.Builder(this).setTitle("Ink color").setItems(arrayOf("Forest","Midnight","Terracotta","Blue")) { _, n -> canvas.inkColor=intArrayOf(Color.rgb(40,91,77),Color.rgb(37,48,44),Color.rgb(167,76,51),Color.rgb(44,96,152))[n]; canvas.eraser=false; (tools.getChildAt(4) as Button).text="Eraser" }.showTracked() })
                tools.addView(button("Width") { AlertDialog.Builder(this).setTitle("Pen width").setItems(arrayOf("Fine","Medium","Bold")) { _, n -> canvas.strokeWidth=floatArrayOf(2.5f,5f,9f)[n] }.showTracked() })
                controls.addView(tools); panel.addView(controls)
                val fingers=Switch(this).apply { text="Draw with finger"; textSize=13f; setTextColor(muted); isChecked=false; setOnCheckedChangeListener { _, checked -> canvas.stylusOnly=!checked } }; panel.addView(fingers)
                panel.addView(label("Stylus is enabled. Scroll with a finger when finger drawing is off.",12f,muted))
                val scroll=ScrollView(this); scroll.addView(canvas,ViewGroup.LayoutParams(-1,-2)); panel.addView(scroll,LinearLayout.LayoutParams(-1,0,1f)); content.addView(panel)
            } else {
                ink=null
                val text=EditText(this).apply { hint="What would you like to remember?\n\nTake your time. This moment is yours."; setText(page!!.text); textSize=18f; gravity=Gravity.TOP; setTextColor(dark); setHintTextColor(muted); background=shape(palette.surface); setPadding(dp(16),dp(16),dp(16),dp(16)); inputType=android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES; setHorizontallyScrolling(false); filters=arrayOf(android.text.InputFilter.LengthFilter(1000000)) }
                text.addTextChangedListener(watcher { page=page?.copy(text=it); changed() })
                content.addView(text,FrameLayout.LayoutParams(-1,-1))
            }
            for(index in 0..1) {
                val tab=tabs.getChildAt(index) as Button
                val active=(index==1)==draw
                tab.alpha=1f; tab.setTextColor(if(active) palette.onAccent else green)
                tab.background=shape(if(active) green else Color.TRANSPARENT,12)
                tab.isSelected=active
            }
        }
        tabs.weight(button("Write text") { if(drawing) showTab(false) }); tabs.weight(button("Pen & paper") { if(!drawing) showTab(true) }); root.addView(tabs)
        root.addView(content,LinearLayout.LayoutParams(-1,0,1f)); gap(root,8)
        title.addTextChangedListener(watcher { page=page?.copy(title=it); changed() }); showTab(drawingTab)
    }
    private fun transcriptDialog() {
        val current=page ?: return
        val transcript=current.transcript
        val body=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(20),dp(8),dp(20),0) }
        body.addView(label(when {
            transcript==null -> "No transcript yet. Transcribe from Pen & paper, or type a transcription below. Original ink is always preserved."
            transcript.isStale(current.strokes) -> "OUT OF DATE: Ink changed after transcription. Review or transcribe again. This warning is included in exports."
            else -> "${transcript.languageTag} · ${if(transcript.edited) "Edited transcript" else "Machine transcript"}. Review for recognition errors. Original ink is preserved."
        },13f,muted))
        val editor=EditText(this).apply { setText(transcript?.text ?: ""); hint="Handwriting transcript (separate from typed entry)"; minLines=4; maxLines=12; gravity=Gravity.TOP; setTextColor(dark); filters=arrayOf(android.text.InputFilter.LengthFilter(1000000)) }
        body.addView(editor)
        AlertDialog.Builder(this).setTitle("Handwriting transcript").setView(body)
            .setNegativeButton("Close",null).setPositiveButton("Save transcript") { _,_ ->
                val latest=page
                if(latest?.id==current.id && !appLock.isLocked) {
                    val text=editor.text.toString()
                    // Editing an old transcript must not silently clear its stale provenance.
                    val updated=if(transcript==null) InkTranscript(text,InkTranscript.fingerprint(current.strokes),LocalInkTranscriber.LANGUAGE,"Manual transcription",true)
                        else transcript.copy(text=text,edited=transcript.edited || text!=transcript.text)
                    transcriptionGeneration++; transcriptionRunning=false
                    page=latest.copy(transcript=updated); changed()
                }
            }.showTracked()
    }
    private fun requestTranscription() {
        val current=page ?: return
        if(transcriptionRunning) { message("Transcription is still running."); return }
        if(current.strokes.isEmpty()) { message("Write with your stylus first."); return }
        fun begin() { if(page?.id==current.id && !appLock.isLocked) transcribeCurrent() }
        fun consent() {
            AlertDialog.Builder(this).setTitle("On-device handwriting recognition")
                .setMessage("Recognize English handwriting with Google ML Kit. The first use needs an approximately 20 MB model download from Google (mobile data may apply). Ink and recognized text are processed on this device, not sent to Google. Google's SDK may send device/app information, identifiers and usage/performance diagnostics, and contact Google for updates. Review every transcript: handwriting, sketches and multi-line layouts may be misread. No journal is uploaded to Agnes. Continue to enable recognition?\n\nTerms & privacy: https://developers.google.com/ml-kit/terms")
                .setNeutralButton("Terms & privacy") { _,_ -> startActivity(Intent(Intent.ACTION_VIEW,android.net.Uri.parse("https://developers.google.com/ml-kit/terms"))) }.setNegativeButton("Not now",null).setPositiveButton("Enable & continue") { _,_ ->
                    if(getSharedPreferences("ink_recognition",MODE_PRIVATE).edit().putBoolean("consent",true).commit()) begin()
                    else message("Could not save recognition preference.")
                }.showTracked()
        }
        fun proceed() { if(getSharedPreferences("ink_recognition",MODE_PRIVATE).getBoolean("consent",false)) begin() else consent() }
        if(current.transcript!=null) AlertDialog.Builder(this).setTitle("Replace transcript?").setMessage("Recognition replaces the existing transcript, including your corrections. Typed entry text and original ink are unchanged.").setNegativeButton("Keep",null).setPositiveButton("Replace") { _,_ -> proceed() }.showTracked() else proceed()
    }
    private fun transcribeCurrent() {
        val snapshot=page ?: return
        val token=++transcriptionGeneration
        transcriptionRunning=true
        status?.text="Checking handwriting model…"
        fun active() = !isDestroyed && !isFinishing && !appLock.isLocked && token==transcriptionGeneration && page?.id==snapshot.id
        fun failed(e:Throwable) { if(active()) { transcriptionRunning=false; status?.text="Transcription did not finish"; error("Could not transcribe",Exception(e.message ?: "Please try again.")) } }
        val client=try { transcriber ?: transcriberFactory(this).also { transcriber=it } } catch(e:Exception) { failed(e); return }
        fun recognize() {
            if(!active()) return
            status?.text="Transcribing on this device…"
            try { client.recognize(snapshot.strokes) { result -> runOnUiThread {
                if(active()) result.fold({ text ->
                    transcriptionRunning=false
                    // Snapshot fingerprint exposes edits made while recognition was running as stale.
                    page=page?.copy(transcript=InkTranscript(text,InkTranscript.fingerprint(snapshot.strokes),LocalInkTranscriber.LANGUAGE,LocalInkTranscriber.ENGINE))
                    changed(); transcriptDialog()
                }, { failed(it) })
            } } } catch(e:Exception) { failed(e) }
        }
        try { client.available { available -> runOnUiThread {
            if(active()) available.fold({ downloaded ->
                if(downloaded) recognize() else {
                    status?.text="Downloading English handwriting model…"
                    try { client.download { result -> runOnUiThread { if(active()) result.fold({ recognize() },{ failed(it) }) } } } catch(e:Exception) { failed(e) }
                }
            }, { failed(it) })
        } } } catch(e:Exception) { failed(e) }
    }
    private fun watcher(action:(String)->Unit)=object:TextWatcher { override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}; override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){ action(s.toString()) }; override fun afterTextChanged(s:Editable?){} }
    private fun changed() { dirty=true; status?.text="Saving…"; handler.removeCallbacks(saveTask); handler.postDelayed(saveTask,450) }
    private fun saveAsync() {
        val snapshot=page ?: return
        if(!dirty) return
        val saved=snapshot.copy(updatedAt=maxOf(System.currentTimeMillis(),snapshot.createdAt,snapshot.updatedAt))
        io.execute {
            val result=runCatching { repository.savePage(saved) }
            runOnUiThread {
                if(!isDestroyed && page == snapshot) result.fold({ page=saved; dirty=false; status?.text="Saved on this device" }, { status?.text="Not saved • ${it.message ?: "storage error"}" })
            }
        }
    }
    private fun saveCurrent():Boolean {
        handler.removeCallbacks(saveTask)
        val current=page ?: return true
        if(!dirty) return true
        return try { val saved=current.copy(updatedAt=maxOf(System.currentTimeMillis(),current.createdAt,current.updatedAt)); io.submit { repository.savePage(saved) }.get(); page=saved; dirty=false; status?.text="Saved on this device"; true } catch(e:Exception) { status?.text="Not saved • ${e.message ?: "storage error"}"; false }
    }
    private fun pageMenu() {
        AlertDialog.Builder(this).setTitle("Page options").setItems(arrayOf("Move to another date","Delete page")) { _,which ->
            if(which==0) { val d=LocalDate.parse(page!!.date); android.app.DatePickerDialog(this,{_,y,m,day -> page=page?.copy(date=LocalDate.of(y,m+1,day).toString()); changed(); if(saveCurrent()) { selected=LocalDate.of(y,m+1,day); month=YearMonth.from(selected); showEditor(page!!) } },d.year,d.monthValue-1,d.dayOfMonth).showTracked() }
            else AlertDialog.Builder(this).setTitle("Delete this page?").setMessage("This removes its text and handwriting from this device. Export a backup first if you want to keep it.").setNegativeButton("Keep",null).setPositiveButton("Delete") { _,_ -> try { handler.removeCallbacks(saveTask); val deleteId=page!!.id; io.submit { repository.deletePage(deleteId) }.get(); dirty=false; showHome() } catch(e:Exception) { error("Could not delete page",e) } }.showTracked()
        }.showTracked()
    }
    private fun appearanceMenu() {
        val modes=Appearance.Mode.values()
        val current=Appearance.mode(this)
        AlertDialog.Builder(this).setTitle("Appearance")
            .setSingleChoiceItems(arrayOf("System · follow device", "Light", "Dark"), current.ordinal) { dialog, which ->
                if(modes[which] != current) {
                    if(!saveCurrent()) { message("Save your page before changing appearance."); dialog.dismiss(); return@setSingleChoiceItems }
                    if(!Appearance.save(this,modes[which])) { message("Could not save appearance. Please try again."); return@setSingleChoiceItems }
                    dialog.dismiss()
                    recreate()
                } else dialog.dismiss()
            }.setNegativeButton("Cancel",null).showTracked()
    }
    private fun AlertDialog.Builder.showTracked() { if(!appLock.isLocked) { val dialog=create(); if(appLock.enabled) dialog.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE); openDialogs.add(dialog); dialog.setOnDismissListener { openDialogs.remove(dialog) }; dialog.show() } }
    private fun android.app.Dialog.showTracked() { if(!appLock.isLocked) { if(appLock.enabled) window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE); openDialogs.add(this); setOnDismissListener { openDialogs.remove(this) }; show() } }
    private fun updateSecureWindow() {
        if(appLock.enabled) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
    }
    private fun showLockScreen() {
        shell(); root.gravity=Gravity.CENTER
        root.addView(label("Papertrail",32f,bold=true)); gap(root,16)
        root.addView(label("A little privacy for your thoughts.",16f,muted)); gap(root,24)
        val unlock=Button(this).apply {
            text="Unlock journal"; isAllCaps=false; minHeight=dp(48); setTextColor(palette.onAccent); background=shape(green)
            setOnClickListener { appLock.unlock { success, reason ->
                if(success) { val entry=page; val unsaved=dirty; if(entry==null) showHome() else { showEditor(entry); if(unsaved) changed() }; pendingResult?.let { pendingResult=null; onActivityResult(it.first,it.second,it.third) } }
                else message(reason ?: "Journal remains locked.")
            } }
        }
        root.addView(unlock,LinearLayout.LayoutParams(-1,dp(52))); gap(root,16)
        root.addView(label("Use an enrolled biometric to continue.",13f,muted))
    }
    private fun lockMenu() {
        AlertDialog.Builder(this).setTitle("Biometric lock")
            .setMessage("${if(appLock.enabled) "Lock is on." else "Lock is off."} Require an enrolled biometric whenever you leave Papertrail. Screenshots and recent-app previews are blocked while enabled. This is an app lock, not database or backup encryption. If biometrics become unavailable, access requires restoring biometric availability on this device; there is no PIN fallback. Keep a backup before enabling.")
            .setPositiveButton(if(appLock.enabled) "Turn off" else "Enable") { _,_ ->
                val completed: (Boolean,String?)->Unit = { success, reason -> updateSecureWindow(); message(if(success) "Biometric lock ${if(appLock.enabled) "enabled" else "disabled"}." else reason ?: "No changes made.") }
                if(appLock.enabled) appLock.disable(completed) else appLock.enable(completed)
            }.setNegativeButton("Cancel",null).showTracked()
    }
    private fun reminderMenu() {
        val settings=CheckInReminders.settings(this)
        AlertDialog.Builder(this).setTitle("Daily check-in")
            .setMessage("A gentle, private reminder on this device. ${if(settings.enabled) "On at %02d:%02d.".format(settings.hour,settings.minute) else "Off by default."} Delivery is approximate and may be delayed by battery settings. No journal content appears in notifications.")
            .setPositiveButton("Choose time") { _,_ ->
                android.app.TimePickerDialog(this,{_,hour,minute ->
                    if(CheckInReminders.save(this,true,hour,minute)) {
                        if(CheckInReminders.needsNotificationPermission(this)) { CheckInReminders.requestNotificationPermission(this,201) }
                        else if(!CheckInReminders.notificationsAllowed(this)) AlertDialog.Builder(this).setTitle("Notifications are blocked").setMessage("Allow Papertrail notifications in Android settings to receive check-ins.").setPositiveButton("Settings") { _,_ -> startActivity(CheckInReminders.notificationSettingsIntent(this)) }.setNegativeButton("Later",null).showTracked()
                        else if(CheckInReminders.reschedule(this)==CheckInReminders.ScheduleResult.SCHEDULED) message("Daily check-in set for %02d:%02d. Delivery is approximate.".format(hour,minute))
                        else message("Your preference was saved, but Android could not schedule the check-in. Try again.")
                    } else message("Could not save your reminder.")
                },settings.hour,settings.minute,android.text.format.DateFormat.is24HourFormat(this)).showTracked()
            }.setNeutralButton("Turn off") { _,_ -> if(CheckInReminders.save(this,false,settings.hour,settings.minute)) message("Daily check-in turned off.") else message("Could not turn off the check-in. Please try again.") }.setNegativeButton("Cancel",null).showTracked()
    }
    override fun onRequestPermissionsResult(requestCode:Int,permissions:Array<out String>,grantResults:IntArray) {
        super.onRequestPermissionsResult(requestCode,permissions,grantResults)
        if(requestCode==201) { val result=CheckInReminders.reschedule(this); message(when(result) { CheckInReminders.ScheduleResult.SCHEDULED -> "Check-in notifications enabled."; CheckInReminders.ScheduleResult.FAILED -> "Could not schedule the check-in. Please try again."; else -> "Check-in is paused. Check notification permissions and your reminder setting." }) }
    }
    private fun settingsMenu() {
        AlertDialog.Builder(this).setTitle("Make it yours").setItems(arrayOf("Appearance · ${Appearance.mode(this).name.lowercase()}", "Biometric lock", "Daily check-in", "Export journal for Agnes", "Backup & restore")) { _, which ->
            when(which) { 0 -> appearanceMenu(); 1 -> lockMenu(); 2 -> reminderMenu(); 3 -> chooseJournalExport(); 4 -> backupMenu() }
        }.setNegativeButton("Close",null).showTracked()
    }
    private fun backupMenu() {
        AlertDialog.Builder(this).setTitle("Your journal, your backup").setMessage("Export contains all dates, text and handwriting as readable JSON. It is not encrypted. Choose a trusted location; some file providers upload to cloud storage. Import never replaces existing pages; conflicts are kept as copies.").setPositiveButton("Export") { _,_ -> if(saveCurrent()) chooseExport() }.setNeutralButton("Import") { _,_ -> if(saveCurrent()) startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type="*/*" },102) }.setNegativeButton("Cancel",null).showTracked()
    }
    private fun chooseJournalExport() {
        AlertDialog.Builder(this).setTitle("Export your journal")
            .setMessage("Exports are readable and unencrypted. Agnes JSON is ready for later dataset import, not an automatic upload. Saved handwriting transcripts are included, with stale warnings if ink changed. Review recognition before exporting; also keep a Papertrail backup for original ink. Choose a trusted destination.")
            .setPositiveButton("Agnes JSON") { _,_ -> journalFormat="agnes"; chooseJournalRange() }
            .setNeutralButton("Readable journal") { _,_ -> journalFormat="markdown"; chooseJournalRange() }
            .setNegativeButton("Cancel",null).showTracked()
    }
    private fun chooseJournalRange() {
        AlertDialog.Builder(this).setTitle("Choose entries").setItems(arrayOf("All journal entries", "Only ${selected.format(prettyDate)}")) { _, which ->
            backupDate=if(which==0) null else selected.toString()
            val count=repository.listPages(backupDate).size
            if(count==0) { message("There are no entries to export yet."); return@setItems }
            val parts=(count+JournalExport.MAX_RECORDS-1)/JournalExport.MAX_RECORDS
            if(journalFormat=="agnes" && parts>1) {
                AlertDialog.Builder(this).setTitle("Choose a part · 1,000 entries maximum")
                    .setItems(Array(parts) { "Part ${it+1} · entries ${it*1000+1}–${minOf(count,(it+1)*1000)}" }) { _, part -> journalPart=part; launchJournalExport() }.showTracked()
            } else { journalPart=0; launchJournalExport() }
        }.showTracked()
    }
    private fun launchJournalExport() {
        startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type=if(journalFormat=="agnes") "application/json" else "text/markdown"
            putExtra(Intent.EXTRA_TITLE,"papertrail-journal-${backupDate ?: "all"}-${journalPart+1}.${if(journalFormat=="agnes") "json" else "md"}")
        },103)
    }
    private fun chooseExport() {
        AlertDialog.Builder(this).setTitle("Export pages").setItems(arrayOf("All journal pages","Only ${selected.format(prettyDate)}")) { _,which ->
            backupDate=if(which==0) null else selected.toString()
            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE); type="application/json"
                putExtra(Intent.EXTRA_TITLE,"papertrail-${backupDate ?: "all-${LocalDate.now()}"}.json")
            },101)
        }.showTracked()
    }
    @Deprecated("Storage Access Framework result")
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if(appLock.isLocked) { pendingResult=Triple(requestCode,resultCode,data); return }
        if(resultCode!=RESULT_OK) return
        val uri=data?.data ?: return
        if(requestCode==103) {
            busy=true; message("Exporting journal…")
            val format=journalFormat; val date=backupDate; val part=journalPart
            io.execute {
                val result=runCatching {
                    val pages=repository.listPages(date).sortedWith(compareBy<JournalPage> { it.date }.thenBy { it.createdAt }.thenBy { it.id })
                    val text=if(format=="agnes") JournalExport.agnes(pages.drop(part*JournalExport.MAX_RECORDS).take(JournalExport.MAX_RECORDS)) else JournalExport.markdown(pages)
                    contentResolver.openOutputStream(uri,"wt")?.use { it.write(text.toByteArray(Charsets.UTF_8)); it.flush() } ?: error("Unable to open destination")
                }
                runOnUiThread { busy=false; if(!isDestroyed) result.fold({ message("Journal exported. Keep a separate backup for original handwriting.") },{ error("Journal export did not finish",Exception(it)) }) }
            }
        } else if(requestCode==101) {
            busy=true; message("Exporting backup…")
            io.execute {
                val result=runCatching {
                    // Validate and serialize before touching a potentially existing destination.
                    val bytes=JournalBackup.encode(repository.listPages(backupDate)).toByteArray(Charsets.UTF_8)
                    contentResolver.openOutputStream(uri,"wt")?.use { it.write(bytes); it.flush() } ?: error("Unable to open destination")
                }
                runOnUiThread { busy=false; if(!isDestroyed) result.fold({ message("Backup exported. Keep it somewhere safe.") },{ error("Export did not finish",Exception(it)) }) }
            }
        } else if(requestCode==102) {
            AlertDialog.Builder(this).setTitle("Import this backup?").setMessage("Valid pages will be added to this device. Identical pages are skipped. Changed pages with the same ID are preserved as copies. Existing pages will not be deleted.").setNegativeButton("Cancel",null).setPositiveButton("Import") { _,_ ->
                busy=true; message("Importing backup…")
                io.execute {
                    val result=runCatching { contentResolver.openInputStream(uri)?.use { repository.importBackup(it) } ?: error("Unable to open backup") }
                    runOnUiThread { busy=false; if(!isDestroyed) result.fold({ summary -> showHome(); message("Imported ${summary.imported} pages · ${summary.skipped} unchanged · ${summary.conflicts} conflict copies") },{ error("Backup could not be imported",Exception(it)) }) }
                }
            }.showTracked()
        }
    }
}
