package com.rustr.recorder

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Bg=Color(0xFF0B0D12); private val Panel=Color(0xFF151922); private val Accent=Color(0xFFFF6B35); private val Muted=Color(0xFF9299A8)
private data class Quality(val label:String,val w:Int,val h:Int)
private val qualities=listOf(Quality("360p",640,360),Quality("480p",854,480),Quality("720p",1280,720),Quality("1080p",1920,1080))
private val rates=listOf(4,8,10,12)
private val frameRates=listOf(30,45,60,90,120)

class MainActivity:ComponentActivity(){
    private var pendingStart:((Int,Intent)->Unit)?=null
    private var pendingProjection:(()->Unit)?=null
    private val permissionLauncher=registerForActivityResult(ActivityResultContracts.RequestPermission()){ granted -> if(granted) pendingProjection?.invoke(); pendingProjection=null }
    private val projectionLauncher=registerForActivityResult(ActivityResultContracts.StartActivityForResult()){ result->
        val data=result.data
        if(result.resultCode==Activity.RESULT_OK&&data!=null)pendingStart?.invoke(result.resultCode,data)
        pendingStart=null
    }
    override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState);window.statusBarColor=android.graphics.Color.rgb(11,13,18);window.navigationBarColor=android.graphics.Color.rgb(11,13,18)
        setContent{ RecorderScreen(onStart={q,f,b,a->requestCapture(q,f,b,a)},onStop={stopCapture()},onOverlay={requestOverlayPermission()}) }
        if(intent?.action==ACTION_FLOAT_START) startFromFloatingButton()
    }
    override fun onNewIntent(intent:Intent){
        super.onNewIntent(intent)
        setIntent(intent)
        if(intent.action==ACTION_FLOAT_START) startFromFloatingButton()
    }
    override fun onResume(){
        super.onResume()
        if(Build.VERSION.SDK_INT<23 || Settings.canDrawOverlays(this)){
            runCatching { if(Build.VERSION.SDK_INT>=26) startForegroundService(Intent(this,FloatingStartService::class.java)) else startService(Intent(this,FloatingStartService::class.java)) }
        }
    }
    private fun startFromFloatingButton(){
        requestCapture(Quality("720p",1280,720),60,4,"INTERNAL")
    }
    companion object { const val ACTION_FLOAT_START="com.rustr.recorder.FLOAT_START" }
    private fun requestCapture(q:Quality,fps:Int,mbps:Int,audio:String){
        if(audio=="INTERNAL"&&Build.VERSION.SDK_INT<29)return
        val valid=runCatching{NativeBridge.validateRecordingConfig(q.w,q.h,fps,mbps*1_000_000)}.getOrDefault(false)
        if(!valid)return
        val launchProjection={
            pendingStart={code,data->
            val service=Intent(this,RecorderService::class.java).apply{
                action=RecorderService.START;putExtra(RecorderService.RESULT,code);putExtra(RecorderService.DATA,data)
                putExtra(RecorderService.WIDTH,q.w);putExtra(RecorderService.HEIGHT,q.h);putExtra(RecorderService.FPS,fps)
                putExtra(RecorderService.BITRATE,mbps*1_000_000);putExtra(RecorderService.AUDIO,audio)
            }
            if(Build.VERSION.SDK_INT>=26)startForegroundService(service) else startService(service)
            }
            val pm=getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projectionLauncher.launch(pm.createScreenCaptureIntent())
        }
        if(audio!="NONE" && checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
            pendingProjection=launchProjection
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        } else launchProjection()
    }
    private fun requestOverlayPermission(){
        if(Build.VERSION.SDK_INT>=23&&!Settings.canDrawOverlays(this)) startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:$packageName")))
        else runCatching { startService(Intent(this,FloatingStartService::class.java)) }
    }
    private fun stopCapture(){startService(Intent(this,RecorderService::class.java).setAction(RecorderService.STOP))}
}

@Composable private fun RecorderScreen(onStart:(Quality,Int,Int,String)->Unit,onStop:()->Unit,onOverlay:()->Unit){
    var quality by remember{mutableStateOf(qualities[2])};var fps by remember{mutableIntStateOf(60)}
    var bitrate by remember{mutableIntStateOf(8)};var audio by remember{mutableStateOf("INTERNAL")}
    var recording by remember{mutableStateOf(false)}
    MaterialTheme(colorScheme=darkColorScheme(primary=Accent,background=Bg,surface=Panel)){
        Surface(Modifier.fillMaxSize(),color=Bg){Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=20.dp,vertical=18.dp),verticalArrangement=Arrangement.spacedBy(16.dp)){
            Row(verticalAlignment=Alignment.CenterVertically){
                Box(Modifier.size(46.dp).background(Accent,RoundedCornerShape(14.dp)),contentAlignment=Alignment.Center){Text("R.",color=Color.White,fontSize=23.sp,fontWeight=FontWeight.Black)}
                Spacer(Modifier.width(12.dp));Column(Modifier.weight(1f)){Text("RustR",color=Color.White,fontSize=25.sp,fontWeight=FontWeight.Bold);Text("SCREEN RECORDER · RUST ENGINE",color=Muted,fontSize=9.sp,letterSpacing=1.1.sp)}
                Text("ARM64",color=Muted,fontSize=10.sp)
            }
            Column(Modifier.fillMaxWidth().background(Panel,RoundedCornerShape(22.dp)).padding(20.dp),horizontalAlignment=Alignment.CenterHorizontally){
                Text(if(recording)"RECORDING SESSION" else "READY TO CAPTURE",color=Muted,fontSize=10.sp,letterSpacing=1.5.sp)
                Spacer(Modifier.height(10.dp));Text(if(recording)"● LIVE" else "RustR",color=if(recording)Accent else Color.White,fontSize=32.sp,fontWeight=FontWeight.Bold)
                Spacer(Modifier.height(6.dp));Text("${quality.label}  ·  ${fps} FPS  ·  ${bitrate} Mbps",color=Muted,fontSize=12.sp)
                Spacer(Modifier.height(16.dp))
                Button(onClick={if(recording){onStop();recording=false}else{onStart(quality,fps,bitrate,audio);recording=true}},colors=ButtonDefaults.buttonColors(containerColor=if(recording)Color(0xFFB83D36)else Accent),modifier=Modifier.fillMaxWidth().height(52.dp),shape=RoundedCornerShape(15.dp)){
                    Text(if(recording)"STOP RECORDING" else "START RECORDING",fontWeight=FontWeight.Bold)
                }
                Text("Video tersimpan otomatis di Movies/RustR.",color=Muted,fontSize=10.sp,modifier=Modifier.padding(top=10.dp))
            }
            SettingSection("VIDEO RESOLUTION"){
                ChoiceRow(qualities.map{it.label},quality.label){label->quality=qualities.first{it.label==label}}
            }
            SettingSection("FRAME RATE"){
                ChoiceRow(frameRates.map{"$it FPS"},"${fps} FPS"){fps=it.substringBefore(" ").toInt()}
                Text("90/120 FPS tergantung kemampuan layar dan encoder perangkat.",color=Muted,fontSize=10.sp)
            }
            SettingSection("VIDEO BITRATE"){
                ChoiceRow(rates.map{"${it} Mbps"},"${bitrate} Mbps"){bitrate=it.substringBefore(" ").toInt()}
            }
            SettingSection("AUDIO SOURCE"){
                Column(verticalArrangement=Arrangement.spacedBy(7.dp)){
                    listOf("INTERNAL" to "Internal audio","MIC" to "Microphone","BOTH" to "Internal + microphone","NONE" to "No audio").forEach{(id,label)->
                        Row(Modifier.fillMaxWidth().background(if(audio==id)Accent.copy(alpha=.12f)else Color.Transparent,RoundedCornerShape(10.dp)).padding(horizontal=10.dp,vertical=7.dp),verticalAlignment=Alignment.CenterVertically){
                            RadioButton(selected=audio==id,onClick={if(id!="INTERNAL"||Build.VERSION.SDK_INT>=29)audio=id},enabled=id!="INTERNAL"||Build.VERSION.SDK_INT>=29)
                            Text(label,color=if(id=="INTERNAL"&&Build.VERSION.SDK_INT<29)Muted else Color.White,fontSize=13.sp)
                            if(id=="INTERNAL"&&Build.VERSION.SDK_INT<29)Text("Android 10+",color=Muted,fontSize=9.sp)
                        }
                    }
                }
            }
            OutlinedButton(onClick=onOverlay,modifier=Modifier.fillMaxWidth()){Text("ENABLE FLOATING RECORD BUTTON")}
            Text("H.264 · MP4 · AAC · Internal audio capture requires Android 10+",color=Muted,fontSize=10.sp)
        }}
    }
}

@Composable private fun SettingSection(title:String,content:@Composable ColumnScope.()->Unit){
    Column(Modifier.fillMaxWidth().background(Panel,RoundedCornerShape(16.dp)).padding(14.dp),verticalArrangement=Arrangement.spacedBy(9.dp)){
        Text(title,color=Muted,fontSize=10.sp,fontWeight=FontWeight.Bold,letterSpacing=1.1.sp);content()
    }
}
@Composable private fun ChoiceRow(items:List<String>,selected:String,onSelect:(String)->Unit){
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
        items.forEach{item->FilterChip(selected=item==selected,onClick={onSelect(item)},label={Text(item,fontSize=11.sp)},modifier=Modifier.weight(1f))}
    }
}
