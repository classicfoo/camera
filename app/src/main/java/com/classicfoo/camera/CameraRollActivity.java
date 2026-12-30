package com.classicfoo.camera;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.pm.PackageManager;
import android.content.*;
import android.database.ContentObserver;
import android.database.Cursor;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;

public final class CameraRollActivity extends Activity {
    private static final int BG=0xff0d0d0d, WHITE=Color.WHITE, MUTED=0xffbcbcbc;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final RollPosition<Uri> roll=new RollPosition<>();
    private final ExecutorService lists=Executors.newSingleThreadExecutor();
    private final ExecutorService images=Executors.newSingleThreadExecutor();
    private Future<?> pendingImage;
    private ImageView photo;
    private TextView status,title;
    private LinearLayout top,actions;
    private View share,trash;
    private Map<Uri,Long> dates=new HashMap<>();
    private boolean controlsVisible=true,trashPending;
    private float zoom=1f,panX,panY;
    private static final int TRASH=43;
    private Uri initial,displayed;
    private boolean active,observing,loading,refreshAgain;
    private int generation;
    private final Runnable refreshTask=this::refresh;
    private final ContentObserver observer=new ContentObserver(handler){
        @Override public void onChange(boolean self){scheduleRefresh();}
        @Override public void onChange(boolean self,Uri uri){scheduleRefresh();}
    };
    private int dp(float d){return Math.round(d*getResources().getDisplayMetrics().density);}
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        String saved=state==null?null:state.getString("photo");
        initial=saved==null?null:Uri.parse(saved);
        build();
    }
    private TextView text(String value,int size,int color){
        TextView t=new TextView(this);t.setText(value);t.setTextSize(size);t.setTextColor(color);t.setGravity(Gravity.CENTER);return t;
    }
    private ImageButton icon(int res,String desc,Runnable action){
        ImageButton b=new ImageButton(this);b.setBackgroundColor(Color.TRANSPARENT);b.setImageResource(res);
        b.setScaleType(ImageView.ScaleType.CENTER_INSIDE);b.setContentDescription(desc);
        b.setOnClickListener(v->action.run());return b;
    }
    private void build(){
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setBackgroundColor(BG);
        if(Build.VERSION.SDK_INT>=35)root.setOnApplyWindowInsetsListener((v,insets)->{
            android.graphics.Insets safe=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(safe.left,safe.top,safe.right,safe.bottom);return insets;
        });
        top=new LinearLayout(this);top.setGravity(Gravity.CENTER_VERTICAL);top.setPadding(dp(8),0,dp(12),0);
        top.addView(icon(R.drawable.ic_lucide_arrow_left,"Back to camera",this::finish),new LinearLayout.LayoutParams(dp(48),dp(48)));
        title=text("Camera roll",17,WHITE);title.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        top.addView(title,new LinearLayout.LayoutParams(0,-1,1));
        top.addView(icon(R.drawable.ic_lucide_grid,"Open full Gallery library",()->{
            if(!CameraMedia.openGallery(this))Toast.makeText(this,"No Gallery app available",Toast.LENGTH_SHORT).show();
        }),new LinearLayout.LayoutParams(dp(48),dp(48)));
        root.addView(top,new LinearLayout.LayoutParams(-1,dp(60)));
        FrameLayout viewport=new FrameLayout(this);viewport.setBackgroundColor(Color.BLACK);
        photo=new ImageView(this);photo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        viewport.addView(photo,new FrameLayout.LayoutParams(-1,-1));
        // Keep previous/next available to accessibility services without
        // reinstating a visible navigation bar.
        photo.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        photo.setAccessibilityDelegate(new View.AccessibilityDelegate(){
            @Override public void onInitializeAccessibilityNodeInfo(View host,AccessibilityNodeInfo info){
                super.onInitializeAccessibilityNodeInfo(host,info);
                if(!trashPending){
                    info.setScrollable(roll.hasNewer()||roll.hasOlder());
                    if(roll.hasOlder())info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
                    if(roll.hasNewer())info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
                }
            }
            @Override public boolean performAccessibilityAction(View host,int action,Bundle args){
                if(!trashPending&&action==AccessibilityNodeInfo.ACTION_SCROLL_FORWARD&&roll.hasOlder()){move(true);return true;}
                if(!trashPending&&action==AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD&&roll.hasNewer()){move(false);return true;}
                return super.performAccessibilityAction(host,action,args);
            }
        });
        status=text("Loading photos…",15,MUTED);status.setGravity(Gravity.CENTER);
        status.setPadding(dp(16),dp(16),dp(16),dp(16));
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        viewport.addView(status,new FrameLayout.LayoutParams(-1,-2,Gravity.CENTER));
        root.addView(viewport,new LinearLayout.LayoutParams(-1,0,1));
        actions=new LinearLayout(this);actions.setGravity(Gravity.CENTER);actions.setPadding(dp(16),0,dp(16),dp(10));
        share=action(R.drawable.ic_lucide_share,"Share",this::sharePhoto);
        trash=action(R.drawable.ic_lucide_trash,"Trash",this::trashPhoto);
        actions.addView(share,new LinearLayout.LayoutParams(0,dp(56),1));actions.addView(trash,new LinearLayout.LayoutParams(0,dp(56),1));
        root.addView(actions,new LinearLayout.LayoutParams(-1,-2));setContentView(root);root.requestApplyInsets();
        getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);
        getWindow().getDecorView().setSystemUiVisibility(0);
        if(Build.VERSION.SDK_INT>=30&&getWindow().getInsetsController()!=null)getWindow().getInsetsController().setSystemBarsAppearance(0,WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS|WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
        ScaleGestureDetector pinch=new ScaleGestureDetector(this,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
            @Override public boolean onScale(ScaleGestureDetector detector){zoom=Math.max(1f,Math.min(4f,zoom*detector.getScaleFactor()));applyZoom();return true;}
        });
        pinch.setQuickScaleEnabled(false);
        GestureDetector taps=new GestureDetector(this,new GestureDetector.SimpleOnGestureListener(){
            @Override public boolean onDown(MotionEvent e){return true;}
            @Override public boolean onSingleTapConfirmed(MotionEvent e){if(displayed!=null&&!trashPending){setControls(!controlsVisible);}return true;}
            @Override public boolean onDoubleTap(MotionEvent e){if(displayed!=null){zoom=zoom>1.01f?1f:2.5f;applyZoom();}return true;}
        });
        viewport.setOnTouchListener(new View.OnTouchListener(){
            float x,y,lastX,lastY;boolean single,wasZoomed;
            @Override public boolean onTouch(View v,MotionEvent e){
                if(trashPending)return true;
                pinch.onTouchEvent(e);taps.onTouchEvent(e);
                switch(e.getActionMasked()){
                    case MotionEvent.ACTION_DOWN:x=lastX=e.getX();y=lastY=e.getY();single=true;wasZoomed=zoom>1.01f;return true;
                    case MotionEvent.ACTION_POINTER_DOWN:single=false;return true;
                    case MotionEvent.ACTION_MOVE:
                        if(single&&zoom>1.01f&&e.getPointerCount()==1){panX+=e.getX()-lastX;panY+=e.getY()-lastY;applyZoom();}
                        lastX=e.getX();lastY=e.getY();return true;
                    case MotionEvent.ACTION_CANCEL:single=false;return true;
                    case MotionEvent.ACTION_UP:
                        float dx=e.getX()-x,dy=e.getY()-y;
                        if(single&&!wasZoomed&&zoom<=1.01f&&Math.abs(dx)>=dp(48)&&Math.abs(dx)>Math.abs(dy)*1.35f)move(dx<0);
                        return true;
                    default:return true;
                }
            }
        });
        navState();
    }
    private View action(int res,String label,Runnable run){
        LinearLayout b=new LinearLayout(this);b.setOrientation(LinearLayout.VERTICAL);b.setGravity(Gravity.CENTER);
        ImageView i=new ImageView(this);i.setImageResource(res);b.addView(i,new LinearLayout.LayoutParams(dp(26),dp(26)));
        TextView t=text(label,12,WHITE);b.addView(t,new LinearLayout.LayoutParams(-1,-2));
        b.setClickable(true);b.setFocusable(true);b.setContentDescription(label+" photo");b.setOnClickListener(v->run.run());return b;
    }
    private void setControls(boolean visible){
        controlsVisible=visible;top.setVisibility(visible?View.VISIBLE:View.GONE);actions.setVisibility(visible?View.VISIBLE:View.GONE);
        photo.post(this::applyZoom);
    }
    private void applyZoom(){
        float mx=photo.getWidth()*(zoom-1)/2f,my=photo.getHeight()*(zoom-1)/2f;
        panX=Math.max(-mx,Math.min(mx,panX));panY=Math.max(-my,Math.min(my,panY));
        photo.setScaleX(zoom);photo.setScaleY(zoom);photo.setTranslationX(panX);photo.setTranslationY(panY);
    }
    private void sharePhoto(){
        Uri uri=roll.current();if(uri==null||trashPending||!uri.equals(displayed))return;
        Intent send=new Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM,uri);
        send.setClipData(ClipData.newRawUri("Photo",uri));send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try{startActivity(Intent.createChooser(send,"Share photo"));}catch(ActivityNotFoundException e){Toast.makeText(this,"No sharing app available",Toast.LENGTH_SHORT).show();}
    }
    private boolean trustedGallery(){
        String digest="a86e93a082e46815d8863dbb2ea119e00c7103dd518472390795892ccadfba67";
        byte[] b=new byte[32];for(int i=0;i<b.length;i++)b[i]=(byte)Integer.parseInt(digest.substring(i*2,i*2+2),16);
        return getPackageManager().hasSigningCertificate("com.classicfoo.gallery",b,PackageManager.CERT_INPUT_SHA256);
    }
    private void trashPhoto(){
        Uri uri=roll.current();if(uri==null||trashPending||!uri.equals(displayed))return;
        try{
            trashPending=true;navState();
            if(Build.VERSION.SDK_INT>=30){
                PendingIntent request=MediaStore.createTrashRequest(getContentResolver(),Collections.singletonList(uri),true);
                startIntentSenderForResult(request.getIntentSender(),TRASH,null,0,0,0);
            }else{
                if(!trustedGallery())throw new ActivityNotFoundException();
                Intent request=new Intent("com.classicfoo.gallery.TRASH_CAMERA_PHOTO")
                    .setClassName("com.classicfoo.gallery","com.classicfoo.gallery.CameraTrashActivity").setData(uri);
                request.setClipData(ClipData.newRawUri("Camera photo",uri));request.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                startActivityForResult(request,TRASH);
            }
        }catch(Exception e){trashPending=false;navState();Toast.makeText(this,"Update Gallery to enable safe Trash from Camera.",Toast.LENGTH_LONG).show();}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==TRASH){trashPending=false;navState();if(result==RESULT_OK)Toast.makeText(this,"Moved to Trash",Toast.LENGTH_SHORT).show();refresh();}
    }
    @Override protected void onResume(){
        super.onResume();active=true;
        if(!observing)try{
            getContentResolver().registerContentObserver(CameraMedia.COLLECTION,true,observer);observing=true;
            getContentResolver().registerContentObserver(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),true,observer);
        }catch(SecurityException ignored){}
        refresh();
    }
    @Override protected void onPause(){
        active=false;handler.removeCallbacks(refreshTask);
        if(observing){getContentResolver().unregisterContentObserver(observer);observing=false;}
        super.onPause();
    }
    @Override protected void onSaveInstanceState(Bundle state){
        super.onSaveInstanceState(state);Uri current=roll.current();if(current!=null)state.putString("photo",current.toString());
    }
    @Override protected void onDestroy(){
        generation++;handler.removeCallbacksAndMessages(null);lists.shutdownNow();images.shutdownNow();super.onDestroy();
    }
    private void scheduleRefresh(){if(active){handler.removeCallbacks(refreshTask);handler.postDelayed(refreshTask,180);}}
    private void refresh(){
        if(!active||isDestroyed())return;
        if(loading){refreshAgain=true;return;}loading=true;
        lists.execute(()->{
            List<Uri> results=new ArrayList<>();Map<Uri,Long> photoDates=new HashMap<>();boolean success=false;
            try(Cursor cursor=CameraMedia.query(getContentResolver())){
                if(cursor!=null){while(cursor.moveToNext()){Uri uri=CameraMedia.uri(cursor.getLong(0));results.add(uri);long date=cursor.getLong(1);photoDates.put(uri,date>0?date:cursor.getLong(2)*1000); }success=true;}
            }catch(Exception ignored){}
            final boolean ok=success;
            handler.post(()->{
                if(isDestroyed())return;loading=false;
                if(ok){
                    Uri previous=roll.current();
                    roll.replace(results,initial);dates=photoDates;initial=null;
                    navState();
                    if(!Objects.equals(previous,roll.current())||!Objects.equals(displayed,roll.current())||roll.current()==null)loadCurrent();
                }else if(roll.current()==null){status.setText("Couldn't load photos. Return to Camera and try again.");status.setVisibility(View.VISIBLE);}
                if(refreshAgain){refreshAgain=false;if(active)refresh();}
            });
        });
    }
    private void navState(){
        Long captured=dates.get(roll.current());
        if(captured==null||captured<=0)title.setText(roll.current()==null?"Camera roll":"Unknown date");
        else {
            java.time.ZoneId zone=java.time.ZoneId.systemDefault();
            java.time.LocalDate day=java.time.Instant.ofEpochMilli(captured).atZone(zone).toLocalDate();
            java.time.LocalDate today=java.time.LocalDate.now(zone);
            title.setText(day.equals(today)?"Today":day.equals(today.minusDays(1))?"Yesterday":
                day.format(java.time.format.DateTimeFormatter.ofPattern("EEE, d MMM uuuu",Locale.getDefault())));
        }
        boolean ready=roll.current()!=null&&roll.current().equals(displayed)&&!trashPending;
        share.setEnabled(ready);share.setAlpha(ready?1f:.35f);trash.setEnabled(ready);trash.setAlpha(ready?1f:.35f);
        photo.setContentDescription(roll.size()==0?"No photo":"Camera photo "+roll.number()+" of "+roll.size());
    }
    private void move(boolean nextOlder){
        if(!trashPending&&(nextOlder?roll.older():roll.newer())){navState();loadCurrent();}
    }
    private void loadCurrent(){
        final Uri requested=roll.current();final int token=++generation;
        if(pendingImage!=null)pendingImage.cancel(true);
        displayed=null;photo.setImageDrawable(null);zoom=1f;panX=panY=0f;applyZoom();navState();
        if(requested==null){status.setText("No photos yet\nTake a photo to start your camera roll.");status.setVisibility(View.VISIBLE);return;}
        status.setText("Loading photo…");status.setVisibility(View.VISIBLE);
        final int target=Math.min(2560,Math.max(768,Math.max(photo.getWidth(),photo.getHeight())>0?
            Math.max(photo.getWidth(),photo.getHeight()):Math.max(getResources().getDisplayMetrics().widthPixels,getResources().getDisplayMetrics().heightPixels)));
        pendingImage=images.submit(()->{
            Bitmap bitmap=null;
            try{
                bitmap=ImageDecoder.decodeBitmap(ImageDecoder.createSource(getContentResolver(),requested),(decoder,info,source)->{
                    int w=info.getSize().getWidth(),h=info.getSize().getHeight();float scale=Math.min(1f,(float)target/Math.max(w,h));
                    decoder.setTargetSize(Math.max(1,Math.round(w*scale)),Math.max(1,Math.round(h*scale)));
                    decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                });
            }catch(Exception|OutOfMemoryError ignored){}
            final Bitmap result=bitmap;
            if(Thread.currentThread().isInterrupted()){if(result!=null)result.recycle();return;}
            handler.post(()->{
                if(isDestroyed()||token!=generation||!requested.equals(roll.current())){if(result!=null)result.recycle();return;}
                if(result!=null){displayed=requested;photo.setImageBitmap(result);status.setVisibility(View.GONE);navState();}
                else {status.setText("Photo unavailable\nSwipe to another photo.");status.setVisibility(View.VISIBLE);}
            });
        });
    }
}
