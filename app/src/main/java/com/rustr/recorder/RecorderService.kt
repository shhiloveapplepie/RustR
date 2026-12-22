package com.rustr.recorder

import android.app.*
import android.content.*
import android.content.ContentValues
import android.provider.MediaStore
import android.os.Environment
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.*
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.view.Surface
import android.view.Gravity
import android.view.WindowManager
import android.graphics.PixelFormat
import android.widget.TextView
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.min

class RecorderService : Service() {
    companion object {
        const val START="com.rustr.recorder.START"; const val STOP="com.rustr.recorder.STOP"
        const val RESULT="resultCode"; const val DATA="resultData"
        const val WIDTH="width"; const val HEIGHT="height"; const val FPS="fps"; const val BITRATE="bitrate"; const val AUDIO="audio"
        private const val CHANNEL="rustr_recording"; private const val NOTIFY=42
    }
    private var projection:MediaProjection?=null
    private var virtualDisplay:VirtualDisplay?=null
    private var video:MediaCodec?=null; private var audio:MediaCodec?=null
    private var surface:Surface?=null; private var muxer:MediaMuxer?=null
    private var audioInputs= mutableListOf<AudioRecord>()
    private var videoTrack=-1; private var audioTrack=-1; private var muxerStarted=false
    private val lock=Any(); private val running=AtomicBoolean(false); private val stopRequested=AtomicBoolean(false); private val lifecycleLock=Any()
    private var videoThread:Thread?=null; private var audioThread:Thread?=null
    private var mode="INTERNAL"
    private var outputFile:File?=null
    private var sessionStartUs=0L
    private var firstVideoPtsUs=-1L
    private var floatingButton:TextView?=null

    override fun onBind(intent:Intent?):IBinder?=null
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        if(intent?.action==STOP){ stopRecording(); return START_NOT_STICKY }
        if(intent?.action!=START) return START_NOT_STICKY
        if(Build.VERSION.SDK_INT>=29) { val types=android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or (if(intent.getStringExtra(AUDIO)=="MIC" || intent.getStringExtra(AUDIO)=="BOTH") android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0); startForeground(NOTIFY,notification("Preparing capture"),types) } else startForeground(NOTIFY,notification("Preparing capture"))
        val w=intent.getIntExtra(WIDTH,1280); val h=intent.getIntExtra(HEIGHT,720)
        val fps=intent.getIntExtra(FPS,60); val bitrate=intent.getIntExtra(BITRATE,8_000_000)
        mode=intent.getStringExtra(AUDIO) ?: "INTERNAL"
        val code=intent.getIntExtra(RESULT,Activity.RESULT_CANCELED)
        @Suppress("DEPRECATION")
        val data=if(Build.VERSION.SDK_INT>=33) intent.getParcelableExtra(DATA,Intent::class.java) else intent.getParcelableExtra(DATA) as? Intent
        if(data==null || code!=Activity.RESULT_OK){ stopSelf(); return START_NOT_STICKY }
        stopRequested.set(false)
        Thread { try { for (left in 3 downTo 1) { if(stopRequested.get()) return@Thread; getSystemService(NotificationManager::class.java).notify(NOTIFY,notification("Starting in $left…")); Thread.sleep(1000) }; synchronized(lifecycleLock) { if(!stopRequested.get()) startCapture(code,data,w,h,fps,bitrate) } } catch(_:Exception){ if(!stopRequested.get()) stopRecording() } }.start()
        return START_NOT_STICKY
    }

    private fun startCapture(code:Int,data:Intent,w:Int,h:Int,fps:Int,bitrate:Int) {
        val pm=getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        sessionStartUs=System.nanoTime()/1000
        projection=pm.getMediaProjection(code,data)
        projection!!.registerCallback(object:MediaProjection.Callback(){ override fun onStop(){ stopRecording() } },null)
        val folder=getExternalFilesDir(android.os.Environment.DIRECTORY_MOVIES) ?: filesDir
        folder.mkdirs()
        val stamp=SimpleDateFormat("yyyyMMdd_HHmmss",Locale.US).format(Date())
        outputFile=File(cacheDir,"RustR_"+stamp+".mp4")
        muxer=MediaMuxer(outputFile!!.absolutePath,MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val vf=MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC,w,h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT,MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE,bitrate); setInteger(MediaFormat.KEY_FRAME_RATE,fps); setInteger(MediaFormat.KEY_I_FRAME_INTERVAL,2)
        }
        val encoders=MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { info ->
            info.isEncoder && info.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_VIDEO_AVC,true) } &&
                info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC).colorFormats.contains(MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
        }
        val selected=(if(Build.VERSION.SDK_INT>=29) {
            encoders.firstOrNull { it.isHardwareAccelerated }
                ?: encoders.firstOrNull { !it.name.contains("google",true) }
                ?: encoders.firstOrNull()
        } else {
            encoders.firstOrNull { !it.name.contains("google",true) }
                ?: encoders.firstOrNull()
        }) ?: error("No H.264 Surface encoder found")
        check(selected.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC).videoCapabilities.areSizeAndRateSupported(w,h,fps.toDouble())) { "Encoder cannot support selected resolution/FPS" }
        video=MediaCodec.createByCodecName(selected.name).apply {
            configure(vf,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE); surface=createInputSurface(); start()
        }
        if(mode!="NONE") setupAudio()
        virtualDisplay=projection!!.createVirtualDisplay("RustR",w,h,resources.displayMetrics.densityDpi,DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,surface,null,null)
        running.set(true)
        videoThread=Thread { drainVideo() }.also{it.start()}
        if(mode!="NONE") audioThread=Thread{ captureAudio() }.also{it.start()}
        getSystemService(NotificationManager::class.java).notify(NOTIFY,notification("Recording ${w}x${h} · ${fps} FPS"))
    }

    private fun setupAudio() {
        if(mode=="INTERNAL" || mode=="BOTH") {
            check(Build.VERSION.SDK_INT>=29){"Internal audio needs Android 10+"}
            val cfg=AudioPlaybackCaptureConfiguration.Builder(projection!!)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA).addMatchingUsage(AudioAttributes.USAGE_GAME).build()
            audioInputs.add(makeRecorder(cfg))
        }
        if(mode=="MIC" || mode=="BOTH") audioInputs.add(makeRecorder(null))
        val af=MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC,44100,1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE,MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE,128000); setInteger(MediaFormat.KEY_MAX_INPUT_SIZE,16384)
        }
        audio=MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply{configure(af,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);start()}
    }

    private fun makeRecorder(cfg:AudioPlaybackCaptureConfiguration?):AudioRecord {
        val fmt=android.media.AudioFormat.Builder().setSampleRate(44100).setChannelMask(android.media.AudioFormat.CHANNEL_IN_MONO).setEncoding(android.media.AudioFormat.ENCODING_PCM_16BIT).build()
        val b=AudioRecord.Builder().setAudioFormat(fmt).setBufferSizeInBytes(16384)
        if(cfg!=null)b.setAudioPlaybackCaptureConfig(cfg) else b.setAudioSource(MediaRecorder.AudioSource.MIC)
        return b.build().also{check(it.state==AudioRecord.STATE_INITIALIZED);it.startRecording()}
    }

    private fun captureAudio() {
        val pcm=ShortArray(2048)
        val extra=ShortArray(2048)
        val info=MediaCodec.BufferInfo()
        val codec=audio ?: return
        try {
            while (running.get()) {
                val n=audioInputs.firstOrNull()?.read(pcm,0,pcm.size) ?: -1
                if (n < 0) break
                if (n == 0) { drainAudio(codec,info); continue }
                if (audioInputs.size>1) {
                    val m=audioInputs[1].read(extra,0,n).coerceAtLeast(0)
                    for(i in 0 until min(n,m)) pcm[i]=((pcm[i].toInt()+extra[i].toInt())/2).toShort()
                }
                val ix=codec.dequeueInputBuffer(10000)
                if(ix>=0) {
                    val b=codec.getInputBuffer(ix) ?: continue
                    b.clear()
                    val count=min(n,b.remaining()/2)
                    for(i in 0 until count) b.putShort(pcm[i])
                    codec.queueInputBuffer(ix,0,count*2,(System.nanoTime()/1000-sessionStartUs).coerceAtLeast(0),0)
                }
                drainAudio(codec,info)
            }
            val eosIndex=codec.dequeueInputBuffer(100000)
            if(eosIndex>=0) codec.queueInputBuffer(eosIndex,0,0,(System.nanoTime()/1000-sessionStartUs).coerceAtLeast(0),MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            drainAudio(codec,info,waitForEos=true)
        } catch (e:Exception) { android.util.Log.e("RustR","Audio encoder drain failed",e) }
    }

    private fun drainVideo() {
        val c=video ?: return
        val info=MediaCodec.BufferInfo()
        var eosSent=false
        var eosSeen=false
        try {
            while(!eosSeen) {
                if(!running.get() && !eosSent) {
                    runCatching { c.signalEndOfInputStream() }
                    eosSent=true
                }
                val ix=c.dequeueOutputBuffer(info,10000)
                if(ix==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) synchronized(lock) {
                    videoTrack=muxer!!.addTrack(c.outputFormat); startMuxerIfReady()
                } else if(ix>=0) {
                    val b=c.getOutputBuffer(ix)
                    if(b!=null && info.size>0) {
                        if(firstVideoPtsUs<0L) firstVideoPtsUs=info.presentationTimeUs
                        info.presentationTimeUs=(info.presentationTimeUs-firstVideoPtsUs).coerceAtLeast(0L)
                        synchronized(lock) {
                            if(muxerStarted) { b.position(info.offset); b.limit(info.offset+info.size); muxer!!.writeSampleData(videoTrack,b,info) }
                        }
                    }
                    eosSeen=(info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0
                    c.releaseOutputBuffer(ix,false)
                }
            }
        } catch (e:Exception) { android.util.Log.e("RustR","Video encoder drain failed",e) }
    }

    private fun drainAudio(c:MediaCodec,info:MediaCodec.BufferInfo,waitForEos:Boolean=false) {
        val deadline=System.nanoTime()+2_000_000_000L
        var eosSeen=false
        do {
            val ix=c.dequeueOutputBuffer(info,10_000)
            if(ix==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) synchronized(lock) {
                audioTrack=muxer!!.addTrack(c.outputFormat); startMuxerIfReady()
            } else if(ix>=0) {
                val b=c.getOutputBuffer(ix)
                if(b!=null && info.size>0) synchronized(lock) {
                    if(muxerStarted) { b.position(info.offset); b.limit(info.offset+info.size); muxer!!.writeSampleData(audioTrack,b,info) }
                }
                eosSeen=(info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0
                c.releaseOutputBuffer(ix,false)
            }
            if(!waitForEos) return
            if(System.nanoTime()>deadline) break
        } while(!eosSeen)
    }

    private fun startMuxerIfReady(){if(!muxerStarted&&videoTrack>=0&&(mode=="NONE"||audioTrack>=0)){muxer!!.start();muxerStarted=true}}


    private fun publishRecording(file:File) {
        if(!file.exists() || file.length()<1024L) {
            file.delete()
            getSystemService(NotificationManager::class.java).notify(43,notification("Recording failed: empty video"))
            return
        }
        var uri:android.net.Uri?=null
        try {
            val values=ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME,file.name)
                put(MediaStore.Video.Media.MIME_TYPE,"video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH,Environment.DIRECTORY_MOVIES+"/RustR")
                put(MediaStore.Video.Media.IS_PENDING,1)
            }
            uri=contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI,values)
                ?: error("MediaStore insert failed")
            val copied=contentResolver.openOutputStream(uri!!,"w")?.use { out ->
                file.inputStream().use { input -> input.copyTo(out) }
            } ?: error("MediaStore output stream unavailable")
            val update=ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING,0) }
            check(contentResolver.update(uri!!,update,null,null)>0) { "Could not finalize saved video" }
            file.delete()
            showSavedNotification(uri!!)
        } catch(e:Exception) {
            uri?.let { runCatching { contentResolver.delete(it,null,null) } }
            getSystemService(NotificationManager::class.java).notify(43,notification("Save failed: "+(e.message ?: "unknown error")))
            android.util.Log.e("RustR","Failed to publish recording",e)
        }
    }

    private fun showFloatingControl() {
        if (Build.VERSION.SDK_INT >= 23 && !android.provider.Settings.canDrawOverlays(this)) return
        val wm=getSystemService(WINDOW_SERVICE) as WindowManager
        val view=TextView(this).apply {
            text="■ STOP"; textSize=13f; setTextColor(android.graphics.Color.WHITE)
            setPadding(24,16,24,16); setBackgroundColor(android.graphics.Color.rgb(220,75,55))
            setOnClickListener { stopRecording() }
        }
        val type=if(Build.VERSION.SDK_INT>=26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE
        val params=WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT,WindowManager.LayoutParams.WRAP_CONTENT,type,WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,PixelFormat.TRANSLUCENT).apply { gravity=Gravity.TOP or Gravity.END; x=20; y=180 }
        runCatching { wm.addView(view,params); floatingButton=view }
    }
    private fun removeFloatingControl() {
        floatingButton?.let { runCatching { (getSystemService(WINDOW_SERVICE) as WindowManager).removeView(it) } }
        floatingButton=null
    }
    private fun showSavedNotification(uri:android.net.Uri) {
        val nm=getSystemService(NotificationManager::class.java)
        val channel="rustr_saved"
        if(Build.VERSION.SDK_INT>=26) nm.createNotificationChannel(NotificationChannel(channel,"Saved recordings",NotificationManager.IMPORTANCE_DEFAULT))
        val open=PendingIntent.getActivity(this,2,Intent(Intent.ACTION_VIEW).setDataAndType(uri,"video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val trim=PendingIntent.getActivity(this,3,Intent(Intent.ACTION_EDIT).setDataAndType(uri,"video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        nm.notify(43,Notification.Builder(this,channel).setSmallIcon(android.R.drawable.ic_media_play).setContentTitle("RustR · Video saved").setContentText("Tap to open recording").setContentIntent(open).setAutoCancel(true).addAction(Notification.Action.Builder(null,"Trim",trim).build()).build())
    }

    private fun notification(msg:String):Notification {
        if(Build.VERSION.SDK_INT>=26)getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL,"RustR recording",NotificationManager.IMPORTANCE_LOW))
        val stop=PendingIntent.getService(this,1,Intent(this,RecorderService::class.java).setAction(STOP),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.presence_video_online).setContentTitle("RustR").setContentText(msg).setOngoing(true).addAction(Notification.Action.Builder(null,"Stop",stop).build()).build()
    }

    private fun stopRecording(){
        stopRequested.set(true)
        synchronized(lifecycleLock) {
        running.set(false)
        removeFloatingControl()
        runCatching{virtualDisplay?.release()};virtualDisplay=null
        audioInputs.forEach{runCatching{it.stop()}}
        runCatching{audioThread?.join(2500)};runCatching{videoThread?.join(3500)}
        audioInputs.forEach{runCatching{it.release()}};audioInputs.clear()
        runCatching{audio?.stop()};runCatching{audio?.release()};audio=null
        runCatching{video?.stop()};runCatching{video?.release()};video=null
        surface?.release();surface=null
        runCatching{if(muxerStarted)muxer?.stop()};runCatching{muxer?.release()};muxer=null
        if(muxerStarted) outputFile?.let { publishRecording(it) } else outputFile?.let { it.delete(); getSystemService(NotificationManager::class.java).notify(43,notification("Recording failed: encoder did not finalize")) }; outputFile=null
        runCatching{projection?.stop()};projection=null
        stopForeground(STOP_FOREGROUND_REMOVE);stopSelf()
        }
    }
    override fun onDestroy(){if(running.get())stopRecording();super.onDestroy()}
}