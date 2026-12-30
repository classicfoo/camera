package com.classicfoo.camera;

import android.Manifest;
import android.content.*;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.database.Cursor;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.provider.Settings;
import android.util.Size;
import android.view.*;
import android.widget.*;
import androidx.activity.ComponentActivity;
import androidx.camera.core.*;
import androidx.camera.core.Camera;
import androidx.camera.core.resolutionselector.*;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;
import com.google.common.util.concurrent.ListenableFuture;
import java.util.*;
import java.util.concurrent.*;

public final class MainActivity extends ComponentActivity {
    private static final int BG=0xff0d0d0d, WHITE=Color.WHITE, MUTED=0xffbcbcbc;
    private static final int MAX_WAITING=4;
    private PreviewView preview;
    private FrameLayout viewfinder;
    private TextView flash, zoom, captureHud;
    private String operationalMessage="Opening camera…";
    private ImageButton switchCamera;
    private Button retry;
    private ImageButton recent;
    private Shutter shutter;
    private Overlay overlay;
    private ProcessCameraProvider provider;
    private Camera camera;
    private ImageCapture capture;
    private Preview previewUseCase;
    private boolean front=false, active=false, loading=false, switching=false, inFlight=false, streaming=false, permissionAsked=false;
    private int rotation=Surface.ROTATION_0, flashMode=ImageCapture.FLASH_MODE_OFF;
    private final ArrayDeque<Integer> waiting=new ArrayDeque<>();
    private final Handler handler=new Handler(Looper.getMainLooper());
    private ExecutorService thumbnailExecutor;
    private OrientationEventListener orientation;
    private Uri recentUri;
    private boolean observingMedia;
    private static final String PHOTO_PATH=Environment.DIRECTORY_DCIM+"/Classicfoo Camera";
    private final Runnable recentRefresh=this::refreshRecent;
    private final ContentObserver mediaObserver=new ContentObserver(handler){
        @Override public void onChange(boolean selfChange,Uri uri){scheduleRecentRefresh();}
        @Override public void onChange(boolean selfChange){scheduleRecentRefresh();}
    };
    private float zoomRatio=1f;
    private int thumbnailGeneration=0;
    private long focusUntil=0;
    private float focusX,focusY;
    private boolean blink=false;
    private long lastSavedTime, doneUntil;
    private final MotionGate motionGate=new MotionGate();
    private String shownHud="";
    private SensorManager motionManager;
    private Sensor motionSensor;
    private final SensorEventListener motionListener=new SensorEventListener(){
        @Override public void onAccuracyChanged(Sensor s,int accuracy){}
        @Override public void onSensorChanged(SensorEvent e){
            if(!active||e.values.length<3)return;
            float a=e.values[0],b=e.values[1],c=e.values[2];
            float magnitude=(float)Math.sqrt(a*a+b*b+c*c);
            // Gyroscope: rad/s; linear acceleration fallback: m/s². Zoom magnifies visible shake.
            float threshold=e.sensor.getType()==Sensor.TYPE_GYROSCOPE?.16f:.55f;
            threshold/=Math.max(1f,Math.min(2f,zoomRatio));
            if(motionGate.update(magnitude,threshold,e.timestamp/1_000_000L))updateHud();
        }
    };

    private int dp(float n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private GradientDrawable rounded(int fill,int border,int radius){GradientDrawable d=new GradientDrawable();d.setColor(fill);d.setCornerRadius(dp(radius));if(border!=0)d.setStroke(dp(1),border);return d;}
    private TextView text(String s,int size,int color){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);t.setGravity(Gravity.CENTER);return t;}
    private Button button(String s,Runnable r){Button b=new Button(this);b.setText(s);b.setAllCaps(false);b.setTextSize(14);b.setTextColor(WHITE);b.setPadding(dp(12),0,dp(12),0);b.setStateListAnimator(null);b.setBackground(rounded(0xff202020,0xff3a3a3a,24));b.setOnClickListener(v->r.run());return b;}
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        thumbnailExecutor=Executors.newSingleThreadExecutor();
        if(state!=null){front=state.getBoolean("front");flashMode=state.getInt("flash",ImageCapture.FLASH_MODE_OFF);}
        build();
        orientation=new OrientationEventListener(this){
            @Override public void onOrientationChanged(int angle){
                if(angle==ORIENTATION_UNKNOWN)return;
                int next=angle>=315||angle<45?Surface.ROTATION_0:angle<135?Surface.ROTATION_270:angle<225?Surface.ROTATION_180:Surface.ROTATION_90;
                if(rotation!=next){rotation=next;positionHud();}
            }
        };
    }
    private void build(){
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setBackgroundColor(BG);
        // API 35 edge-to-edge: keep controls clear of system bars and cutouts.
        if(Build.VERSION.SDK_INT>=35)root.setOnApplyWindowInsetsListener((v,insets)->{
            android.graphics.Insets safe=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(safe.left,safe.top,safe.right,safe.bottom);return insets;
        });
        LinearLayout top=new LinearLayout(this);top.setGravity(Gravity.CENTER_VERTICAL);top.setPadding(dp(16),dp(4),dp(16),dp(4));
        flash=text("Flash off",14,WHITE);flash.setBackground(rounded(0xff202020,0xff363636,24));flash.setPadding(dp(12),0,dp(12),0);flash.setOnClickListener(v->cycleFlash());flash.setContentDescription("Flash off. Tap to change flash mode");flash.setCompoundDrawablePadding(dp(6));
        top.addView(flash,new LinearLayout.LayoutParams(-2,dp(46)));
        TextView mode=text("PHOTO",13,MUTED);mode.setLetterSpacing(.1f);
        top.addView(mode,new LinearLayout.LayoutParams(0,-2,1));
        zoom=text("1×",15,WHITE);zoom.setBackground(rounded(0xff202020,0xff363636,24));zoom.setOnClickListener(v->resetZoom());zoom.setContentDescription("Reset zoom");
        top.addView(zoom,new LinearLayout.LayoutParams(dp(58),dp(46)));root.addView(top,new LinearLayout.LayoutParams(-1,dp(62)));
        viewfinder=new FrameLayout(this);viewfinder.setBackgroundColor(Color.BLACK);preview=new PreviewView(this);
        preview.setImplementationMode(PreviewView.ImplementationMode.COMPATIBLE);
        preview.setScaleType(PreviewView.ScaleType.FIT_CENTER);
        viewfinder.addView(preview,new FrameLayout.LayoutParams(-1,-1));
        overlay=new Overlay();viewfinder.addView(overlay,new FrameLayout.LayoutParams(-1,-1));
        captureHud=text("",16,WHITE);captureHud.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        captureHud.setPadding(dp(16),dp(10),dp(16),dp(10));captureHud.setBackground(rounded(0xe8111111,0,28));
        captureHud.setGravity(Gravity.CENTER);captureHud.setCompoundDrawablePadding(dp(7));captureHud.setVisibility(View.GONE);captureHud.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        FrameLayout.LayoutParams hudParams=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.CENTER_HORIZONTAL);
        viewfinder.addView(captureHud,hudParams);
        viewfinder.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->positionHud());
        captureHud.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->positionHud());
        retry=button("Enable camera",this::retryCamera);
        FrameLayout.LayoutParams rp=new FrameLayout.LayoutParams(-2,dp(50),Gravity.CENTER);viewfinder.addView(retry,rp);retry.setVisibility(View.GONE);
        root.addView(viewfinder,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout controls=new LinearLayout(this);controls.setGravity(Gravity.CENTER_VERTICAL);controls.setPadding(dp(24),0,dp(24),dp(16));
        recent=new ImageButton(this);recent.setContentDescription("View most recent photo");recent.setScaleType(ImageView.ScaleType.CENTER_CROP);
        recent.setPadding(dp(3),dp(3),dp(3),dp(3));recent.setBackground(rounded(0xff242424,0xff565656,12));recent.setClipToOutline(true);
        recent.setScaleType(ImageView.ScaleType.CENTER_INSIDE);recent.setImageResource(R.drawable.ic_lucide_image);recent.setOnClickListener(v->openRecent());
        controls.addView(recent,new LinearLayout.LayoutParams(dp(58),dp(58)));
        FrameLayout middle=new FrameLayout(this);shutter=new Shutter();FrameLayout.LayoutParams sp=new FrameLayout.LayoutParams(dp(86),dp(86),Gravity.CENTER);middle.addView(shutter,sp);controls.addView(middle,new LinearLayout.LayoutParams(0,dp(100),1));
        switchCamera=new ImageButton(this);switchCamera.setContentDescription("Switch front or rear camera");
        switchCamera.setBackground(rounded(0xff202020,0xff3a3a3a,28));switchCamera.setImageResource(R.drawable.ic_lucide_switch_camera);
        switchCamera.setScaleType(ImageView.ScaleType.CENTER_INSIDE);switchCamera.setOnClickListener(v->switchLens());
        controls.addView(switchCamera,new LinearLayout.LayoutParams(dp(58),dp(58)));
        root.addView(controls,new LinearLayout.LayoutParams(-1,-2));setContentView(root);
        preview.getPreviewStreamState().observe(this,s->{streaming=s==PreviewView.StreamState.STREAMING;if(streaming){switching=false;if(!inFlight)setStatus("Ready");}else if(active&&provider!=null&&!inFlight){setStatus("Opening camera…");}updateControls();positionHud();});
        ScaleGestureDetector pinch=new ScaleGestureDetector(this,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
            @Override public boolean onScale(ScaleGestureDetector d){
                Camera c=camera;if(c==null||!streaming)return false;
                ZoomState z=c.getCameraInfo().getZoomState().getValue();if(z==null)return false;
                float next=Math.max(z.getMinZoomRatio(),Math.min(z.getMaxZoomRatio(),zoomRatio*d.getScaleFactor()));
                zoomRatio=next;c.getCameraControl().setZoomRatio(next);showZoom(next);return true;
            }
        });
        GestureDetector tap=new GestureDetector(this,new GestureDetector.SimpleOnGestureListener(){
            @Override public boolean onDown(android.view.MotionEvent event){return true;}
            @Override public boolean onSingleTapUp(android.view.MotionEvent event){if(!pinch.isInProgress())focus(event.getX(),event.getY());return true;}
        });
        preview.setOnTouchListener((v,e)->{pinch.onTouchEvent(e);if(e.getPointerCount()==1&&!pinch.isInProgress())tap.onTouchEvent(e);return true;});
        updateControls();
    }
    @Override protected void onResume(){
        super.onResume();active=true;getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        observeMedia();refreshRecent();startMotion();
        if(orientation!=null&&orientation.canDetectOrientation())orientation.enable();
        if(checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED){
            if(provider==null)connect();else if(camera==null)bind();
            streaming=preview.getPreviewStreamState().getValue()==PreviewView.StreamState.STREAMING;
            if(streaming&&!inFlight)setStatus("Ready");
        }else{showPermission();if(!permissionAsked){permissionAsked=true;requestPermissions(new String[]{Manifest.permission.CAMERA},20);}}
        updateControls();
    }
    @Override protected void onPause(){active=false;stopMotion();doneUntil=0;stopObservingMedia();handler.removeCallbacks(recentRefresh);waiting.clear();if(orientation!=null)orientation.disable();getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);updateControls();super.onPause();}
    @Override protected void onSaveInstanceState(Bundle b){super.onSaveInstanceState(b);b.putBoolean("front",front);b.putInt("flash",flashMode);}
    @Override protected void onDestroy(){stopMotion();stopObservingMedia();handler.removeCallbacksAndMessages(null);if(thumbnailExecutor!=null)thumbnailExecutor.shutdownNow();super.onDestroy();}
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] result){super.onRequestPermissionsResult(request,permissions,result);if(request==20){if(result.length>0&&result[0]==PackageManager.PERMISSION_GRANTED){retry.setVisibility(View.GONE);connect();}else showPermission();}}
    private void showPermission(){setStatus("Camera access is required");retry.setText("Enable camera");retry.setVisibility(View.VISIBLE);}
    private void retryCamera(){
        if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){
            if(permissionAsked&&!shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)){startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName())));}
            else{permissionAsked=true;requestPermissions(new String[]{Manifest.permission.CAMERA},20);}
        }else if(provider==null)connect();else bind();
    }
    private void connect(){
        if(loading||provider!=null||isDestroyed())return;
        loading=true;setStatus("Opening camera…");retry.setVisibility(View.GONE);
        ListenableFuture<ProcessCameraProvider> future=ProcessCameraProvider.getInstance(this);
        future.addListener(()->{loading=false;if(isDestroyed())return;try{provider=future.get();bind();}catch(Exception e){fail("Could not open camera");}},ContextCompat.getMainExecutor(this));
    }
    private void bind(){
        if(provider==null||isDestroyed())return;
        if(camera!=null){camera.getCameraInfo().getZoomState().removeObservers(this);camera.getCameraInfo().getCameraState().removeObservers(this);}
        switching=true;streaming=false;capture=null;camera=null;previewUseCase=null;waiting.clear();updateControls();retry.setVisibility(View.GONE);setStatus("Opening camera…");
        try{
            CameraSelector requested=front?CameraSelector.DEFAULT_FRONT_CAMERA:CameraSelector.DEFAULT_BACK_CAMERA;
            if(!provider.hasCamera(requested)){front=!front;requested=front?CameraSelector.DEFAULT_FRONT_CAMERA:CameraSelector.DEFAULT_BACK_CAMERA;}
            ResolutionSelector resolution=new ResolutionSelector.Builder().setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY).setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY).build();
            Preview p=new Preview.Builder().setResolutionSelector(new ResolutionSelector.Builder().setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY).build()).build();
            capture=new ImageCapture.Builder().setResolutionSelector(resolution).setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).setJpegQuality(100).setTargetRotation(rotation).build();
            provider.unbindAll();p.setSurfaceProvider(preview.getSurfaceProvider());camera=provider.bindToLifecycle(this,requested,p,capture);previewUseCase=p;positionHud();
            if(!camera.getCameraInfo().hasFlashUnit())flashMode=ImageCapture.FLASH_MODE_OFF;
            capture.setFlashMode(flashMode);
            camera.getCameraInfo().getZoomState().observe(this,z->{if(camera!=null&&z!=null){zoomRatio=z.getZoomRatio();showZoom(zoomRatio);}});
            camera.getCameraInfo().getCameraState().observe(this,state->{if(state.getError()!=null&&!inFlight){setStatus("Camera unavailable");retry.setText("Retry");retry.setVisibility(View.VISIBLE);updateControls();}});
            zoomRatio=1f;showZoom(1f);updateControls();
        }catch(Exception e){android.util.Log.w("Camera","Bind failed",e);fail("Camera couldn't start. Try again.");}
    }
    private void fail(String message){camera=null;capture=null;previewUseCase=null;switching=false;streaming=false;setStatus(message);retry.setText("Retry");retry.setVisibility(View.VISIBLE);updateControls();}
    private void startMotion(){
        motionGate.reset();motionManager=getSystemService(SensorManager.class);
        if(motionManager==null)return;
        motionSensor=motionManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
        if(motionSensor==null)motionSensor=motionManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION);
        if(motionSensor!=null)motionManager.registerListener(motionListener,motionSensor,SensorManager.SENSOR_DELAY_GAME);
        updateHud();
    }
    private void stopMotion(){
        if(motionManager!=null)motionManager.unregisterListener(motionListener);
        motionGate.reset();updateHud();
    }
    // Remove duplicate bottom labels. Only essential feedback appears in the viewfinder.
    private void setStatus(String message){
        if(message.equals("Ready")||message.equals("Saved to Gallery")||message.startsWith("Capturing"))
            operationalMessage="";
        else operationalMessage=message;
        updateHud();
    }
    private void updateHud(){
        if(captureHud==null)return;
        MotionGate.Hud next=MotionGate.hud(active,ready(),inFlight,SystemClock.elapsedRealtime()<doneUntil,motionGate.moving());
        String message="";int hudIcon=0;
        if(active&&!inFlight&&!operationalMessage.isEmpty())message=operationalMessage;
        else switch(next){
            case HIDDEN:break;
            case STEADIER:message="Hold steadier";hudIcon=R.drawable.ic_lucide_vibrate;break;
            case HOLD:message="Hold still";hudIcon=R.drawable.ic_lucide_hand;break;
            case HOLD_MOVING:message="Hold still · movement detected";hudIcon=R.drawable.ic_lucide_vibrate;break;
            case DONE:message="Done";hudIcon=R.drawable.ic_lucide_check;break;
        }
        if(message.equals(shownHud))return;
        shownHud=message;
        captureHud.setCompoundDrawablesRelativeWithIntrinsicBounds(hudIcon,0,0,0);
        if(message.isEmpty())captureHud.setVisibility(View.GONE);
        else{captureHud.setText(message);captureHud.setVisibility(View.VISIBLE);positionHud();captureHud.post(this::positionHud);}
    }
    private void positionHud(){
        if(captureHud==null||viewfinder==null)return;
        int vw=viewfinder.getWidth(),vh=viewfinder.getHeight();
        if(vw<=0||vh<=0)return;
        float iw=3,ih=4;
        if(previewUseCase!=null){
            ResolutionInfo info=previewUseCase.getResolutionInfo();
            if(info!=null){
                Rect crop=info.getCropRect();if(crop.width()>0&&crop.height()>0){
                    boolean turn=info.getRotationDegrees()%180!=0;
                    iw=turn?crop.height():crop.width();ih=turn?crop.width():crop.height();
                }
            }
        }
        HudPlacement.Rect image=HudPlacement.fit(vw,vh,iw,ih);
        int margin=dp(15),maxWidth=Math.max(dp(48),Math.round(((rotation&1)==0?image.width():image.height())-margin*2));
        if(captureHud.getMaxWidth()!=maxWidth)captureHud.setMaxWidth(maxWidth);
        captureHud.setRotation(rotation==Surface.ROTATION_270?-90:rotation*90);
        if(captureHud.getWidth()<=0||captureHud.getHeight()<=0)return;
        float[] point=HudPlacement.anchor(image,captureHud.getWidth(),captureHud.getHeight(),rotation,margin);
        captureHud.setX(point[0]);captureHud.setY(point[1]);
    }
    private boolean ready(){return active&&streaming&&!switching&&capture!=null;}
    private void updateControls(){
        if(shutter==null)return;
        shutter.setEnabled(ready()&&waiting.size()<MAX_WAITING);shutter.setAlpha(shutter.isEnabled()?1f:.35f);
        boolean canSwitch=false;try{canSwitch=provider!=null&&provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)&&provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA);}catch(Exception ignored){}
        switchCamera.setEnabled(ready()&&!inFlight&&waiting.isEmpty()&&canSwitch);switchCamera.setAlpha(switchCamera.isEnabled()?1f:.35f);
        boolean hasFlash=camera!=null&&camera.getCameraInfo().hasFlashUnit();flash.setEnabled(ready()&&!inFlight&&hasFlash);flash.setAlpha(flash.isEnabled()?1f:.35f);
        String fs=flashMode==ImageCapture.FLASH_MODE_AUTO?"Flash auto":flashMode==ImageCapture.FLASH_MODE_ON?"Flash on":"Flash off";
        flash.setText(fs);flash.setCompoundDrawablesWithIntrinsicBounds(flashMode==ImageCapture.FLASH_MODE_OFF?R.drawable.ic_lucide_zap_off:R.drawable.ic_lucide_zap,0,0,0);flash.setContentDescription(fs+(hasFlash?". Tap to change flash mode":". Flash unavailable"));
        zoom.setEnabled(ready());updateHud();
    }
    private void switchLens(){if(!ready()||inFlight||!waiting.isEmpty())return;front=!front;bind();}
    private void cycleFlash(){if(!ready()||inFlight||camera==null||!camera.getCameraInfo().hasFlashUnit())return;flashMode=flashMode==ImageCapture.FLASH_MODE_OFF?ImageCapture.FLASH_MODE_AUTO:flashMode==ImageCapture.FLASH_MODE_AUTO?ImageCapture.FLASH_MODE_ON:ImageCapture.FLASH_MODE_OFF;capture.setFlashMode(flashMode);updateControls();}
    private void resetZoom(){if(camera!=null){ZoomState z=camera.getCameraInfo().getZoomState().getValue();if(z!=null)camera.getCameraControl().setZoomRatio(Math.max(z.getMinZoomRatio(),Math.min(1f,z.getMaxZoomRatio())));}}
    private void showZoom(float factor){zoom.setText(String.format(Locale.ROOT,"%.1f×",factor).replace(".0×","×"));}
    private void focus(float x,float y){
        if(!ready()||camera==null)return;
        MeteringPoint point=preview.getMeteringPointFactory().createPoint(x,y);
        FocusMeteringAction action=new FocusMeteringAction.Builder(point,FocusMeteringAction.FLAG_AF|FocusMeteringAction.FLAG_AE).setAutoCancelDuration(3,TimeUnit.SECONDS).build();
        if(!camera.getCameraInfo().isFocusMeteringSupported(action))return;
        focusX=x;focusY=y;focusUntil=SystemClock.elapsedRealtime()+900;overlay.invalidate();handler.postDelayed(overlay::invalidate,910);
        camera.getCameraControl().startFocusAndMetering(action);
    }
    private void requestShot(){
        if(!ready()||waiting.size()>=MAX_WAITING)return;
        waiting.add(rotation);if(inFlight)setStatus("Capturing · "+waiting.size()+" queued");startNext();updateControls();
    }
    private void startNext(){
        if(inFlight||!ready()||waiting.isEmpty())return;
        final ImageCapture current=capture;int target=waiting.removeFirst();
        inFlight=true;doneUntil=0;current.setTargetRotation(target);
        setStatus(waiting.isEmpty()?"Capturing…":"Capturing · "+waiting.size()+" queued");updateControls();
        blink=true;overlay.invalidate();handler.postDelayed(()->{blink=false;overlay.invalidate();},90);
        shutter.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        ContentValues values=new ContentValues();
        values.put(MediaStore.Images.Media.DISPLAY_NAME,"IMG_"+new java.text.SimpleDateFormat("yyyyMMdd_HHmmss_SSS",Locale.ROOT).format(new Date())+".jpg");
        values.put(MediaStore.Images.Media.MIME_TYPE,"image/jpeg");
        values.put(MediaStore.Images.Media.RELATIVE_PATH,PHOTO_PATH);
        ImageCapture.OutputFileOptions options=new ImageCapture.OutputFileOptions.Builder(getContentResolver(),MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values).build();
        try{current.takePicture(options,ContextCompat.getMainExecutor(this),new ImageCapture.OnImageSavedCallback(){
            @Override public void onImageSaved(ImageCapture.OutputFileResults result){
                if(!isDestroyed()&&active)scheduleRecentRefresh();
                shotCompleted(true);
            }
            @Override public void onError(ImageCaptureException e){android.util.Log.w("Camera","Capture failed",e);shotCompleted(false);}
        });}catch(RuntimeException e){android.util.Log.w("Camera","Capture failed",e);shotCompleted(false);}
    }
    private void shotCompleted(boolean ok){
        inFlight=false;if(isDestroyed())return;
        lastSavedTime=SystemClock.elapsedRealtime();
        if(!ok){waiting.clear();doneUntil=0;setStatus("Couldn't save photo. Try again.");Toast.makeText(this,"Photo not saved",Toast.LENGTH_SHORT).show();}
        else if(waiting.isEmpty()){
            setStatus("Saved to Gallery");
            if(active)doneUntil=SystemClock.elapsedRealtime()+1000;
            long stamp=lastSavedTime;handler.postDelayed(()->{
                if(lastSavedTime==stamp){if(active&&ready()&&!inFlight)setStatus("Ready");updateHud();}
            },1000);
        }
        if(active&&ok)startNext();updateControls();
    }
    // MediaStore is the source of truth; a cached thumbnail is not evidence a photo still exists.
    private void observeMedia(){
        if(observingMedia)return;
        try{
            getContentResolver().registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,true,mediaObserver);
            observingMedia=true;
            getContentResolver().registerContentObserver(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),true,mediaObserver);
        }catch(SecurityException ignored){}
    }
    private void stopObservingMedia(){
        if(observingMedia){getContentResolver().unregisterContentObserver(mediaObserver);observingMedia=false;}
    }
    private void scheduleRecentRefresh(){
        if(!active||isDestroyed())return;
        handler.removeCallbacks(recentRefresh);handler.postDelayed(recentRefresh,150);
    }
    private void refreshRecent(){
        if(!active||isDestroyed()||thumbnailExecutor==null||thumbnailExecutor.isShutdown())return;
        final int generation=++thumbnailGeneration;
        final int thumbnailSize=dp(96);
        recent.setEnabled(false);
        thumbnailExecutor.execute(()->{
            Uri uri=null;Bitmap thumbnail=null;
            Uri collection=MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
            String where="("+MediaStore.Images.Media.RELATIVE_PATH+"=? OR "+MediaStore.Images.Media.RELATIVE_PATH+"=?) AND "+MediaStore.Images.Media.IS_PENDING+"=0";
            if(Build.VERSION.SDK_INT>=30)where+=" AND "+MediaStore.Images.Media.IS_TRASHED+"=0";
            String[] args={PHOTO_PATH+"/",PHOTO_PATH};
            try(Cursor cursor=getContentResolver().query(collection,new String[]{MediaStore.Images.Media._ID},where,args,
                MediaStore.Images.Media.DATE_ADDED+" DESC, "+MediaStore.Images.Media._ID+" DESC")){
                if(cursor!=null)while(cursor.moveToNext()){
                    Uri candidate=ContentUris.withAppendedId(collection,cursor.getLong(0));
                    try{
                        Bitmap bmp=getContentResolver().loadThumbnail(candidate,new Size(thumbnailSize,thumbnailSize),null);
                        if(bmp!=null){uri=candidate;thumbnail=bmp;break;}
                    }catch(Exception ignored){/* deletion may have raced the query; try the preceding photo */}
                }
            }catch(Exception ex){android.util.Log.w("Camera","Recent photo lookup failed",ex);}
            final Uri found=uri;final Bitmap image=thumbnail;
            runOnUiThread(()->{
                if(generation!=thumbnailGeneration||isDestroyed())return;
                recentUri=found;
                if(image==null){recent.setScaleType(ImageView.ScaleType.CENTER_INSIDE);recent.setImageResource(R.drawable.ic_lucide_image);}
                else{recent.setScaleType(ImageView.ScaleType.CENTER_CROP);recent.setImageBitmap(image);}
                recent.setContentDescription(found==null?"Open Gallery":"View most recent photo");
                recent.setEnabled(true);
            });
        });
    }
    private void openRecent(){
        try{
            if(recentUri!=null){
                Intent i=new Intent(Intent.ACTION_VIEW).setDataAndType(recentUri,"image/jpeg").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(i);
            }else startActivity(new Intent(Intent.ACTION_VIEW,MediaStore.Images.Media.EXTERNAL_CONTENT_URI));
        }catch(ActivityNotFoundException|SecurityException e){scheduleRecentRefresh();Toast.makeText(this,"Open Gallery to view photos",Toast.LENGTH_SHORT).show();}
    }
    @Override public boolean onKeyDown(int code,KeyEvent e){
        if(code==KeyEvent.KEYCODE_VOLUME_UP||code==KeyEvent.KEYCODE_VOLUME_DOWN){if(e.getRepeatCount()==0)requestShot();return true;}return super.onKeyDown(code,e);
    }
    private final class Shutter extends View{
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        Shutter(){super(MainActivity.this);setContentDescription("Take photo");setFocusable(true);setClickable(true);setOnClickListener(v->requestShot());}
        @Override public CharSequence getAccessibilityClassName(){return Button.class.getName();}
        @Override protected void onDraw(Canvas c){float x=getWidth()/2f,y=getHeight()/2f,r=Math.min(x,y)-dp(4);p.setColor(WHITE);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(dp(3));c.drawCircle(x,y,r,p);p.setStyle(Paint.Style.FILL);c.drawCircle(x,y,r-dp(7),p);}
    }
    private final class Overlay extends View{
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        Overlay(){super(MainActivity.this);setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);}
        @Override protected void onDraw(Canvas c){if(blink)c.drawColor(0x50ffffff);if(SystemClock.elapsedRealtime()<focusUntil){p.setColor(WHITE);p.setStrokeWidth(dp(1.5f));p.setStyle(Paint.Style.STROKE);float r=dp(32);c.drawRoundRect(focusX-r,focusY-r,focusX+r,focusY+r,dp(4),dp(4),p);}}
    }
}
