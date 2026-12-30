package com.classicfoo.camera;

import android.app.Activity;
import android.content.*;
import android.database.ContentObserver;
import android.database.Cursor;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.view.*;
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
    private TextView counter,status;
    private LinearLayout newer,older;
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
    private GradientDrawable pill(){
        GradientDrawable d=new GradientDrawable();d.setColor(0xff202020);d.setStroke(dp(1),0xff393939);d.setCornerRadius(dp(24));return d;
    }
    private ImageButton icon(int res,String desc,Runnable action){
        ImageButton b=new ImageButton(this);b.setBackgroundColor(Color.TRANSPARENT);b.setImageResource(res);
        b.setScaleType(ImageView.ScaleType.CENTER_INSIDE);b.setContentDescription(desc);
        b.setOnClickListener(v->action.run());return b;
    }
    private LinearLayout direction(int res,String name,Runnable action){
        LinearLayout b=new LinearLayout(this);b.setOrientation(LinearLayout.HORIZONTAL);b.setGravity(Gravity.CENTER);
        b.setPadding(dp(8),0,dp(8),0);b.setBackground(pill());
        ImageView i=new ImageView(this);i.setImageResource(res);i.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        TextView label=text(name,13,WHITE);
        // Keep previous/newer and next/older labels readable on small screens.
        if(name.equals("Newer")){b.addView(i,new LinearLayout.LayoutParams(dp(24),dp(24)));b.addView(label);}
        else{b.addView(label);b.addView(i,new LinearLayout.LayoutParams(dp(24),dp(24)));}
        b.setContentDescription(name+" photo");b.setFocusable(true);b.setClickable(true);
        b.setOnClickListener(v->action.run());return b;
    }
    private void build(){
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setBackgroundColor(BG);
        if(Build.VERSION.SDK_INT>=35)root.setOnApplyWindowInsetsListener((v,insets)->{
            android.graphics.Insets safe=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(safe.left,safe.top,safe.right,safe.bottom);return insets;
        });
        LinearLayout top=new LinearLayout(this);top.setGravity(Gravity.CENTER_VERTICAL);top.setPadding(dp(8),0,dp(12),0);
        top.addView(icon(R.drawable.ic_lucide_arrow_left,"Back to camera",this::finish),new LinearLayout.LayoutParams(dp(48),dp(48)));
        TextView title=text("Camera roll",17,WHITE);title.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        top.addView(title,new LinearLayout.LayoutParams(0,-1,1));
        TextView gallery=text("Gallery",14,WHITE);gallery.setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_lucide_image,0,0,0);
        gallery.setCompoundDrawablePadding(dp(6));gallery.setBackground(pill());gallery.setPadding(dp(12),0,dp(12),0);
        gallery.setOnClickListener(v->{if(!CameraMedia.openGallery(this))Toast.makeText(this,"No Gallery app available",Toast.LENGTH_SHORT).show();});
        gallery.setContentDescription("Open full Gallery library");gallery.setFocusable(true);
        top.addView(gallery,new LinearLayout.LayoutParams(-2,dp(44)));root.addView(top,new LinearLayout.LayoutParams(-1,dp(60)));
        FrameLayout viewport=new FrameLayout(this);viewport.setBackgroundColor(Color.BLACK);
        photo=new ImageView(this);photo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        viewport.addView(photo,new FrameLayout.LayoutParams(-1,-1));
        status=text("Loading photos…",15,MUTED);status.setGravity(Gravity.CENTER);
        status.setPadding(dp(16),dp(16),dp(16),dp(16));
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        viewport.addView(status,new FrameLayout.LayoutParams(-1,-2,Gravity.CENTER));
        root.addView(viewport,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout footer=new LinearLayout(this);footer.setGravity(Gravity.CENTER_VERTICAL);footer.setPadding(dp(16),dp(12),dp(16),dp(12));
        newer=direction(R.drawable.ic_lucide_chevron_left,"Newer",()->move(false));
        older=direction(R.drawable.ic_lucide_chevron_right,"Older",()->move(true));
        footer.addView(newer,new LinearLayout.LayoutParams(dp(96),dp(44)));
        counter=text("",14,MUTED);counter.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        footer.addView(counter,new LinearLayout.LayoutParams(0,dp(44),1));
        footer.addView(older,new LinearLayout.LayoutParams(dp(96),dp(44)));
        root.addView(footer,new LinearLayout.LayoutParams(-1,-2));setContentView(root);root.requestApplyInsets();
        viewport.setOnTouchListener(new View.OnTouchListener(){
            float x,y;boolean single;
            @Override public boolean onTouch(View v,MotionEvent e){
                switch(e.getActionMasked()){
                    case MotionEvent.ACTION_DOWN:x=e.getX();y=e.getY();single=true;return true;
                    case MotionEvent.ACTION_POINTER_DOWN:single=false;return true;
                    case MotionEvent.ACTION_CANCEL:single=false;return true;
                    case MotionEvent.ACTION_UP:
                        float dx=e.getX()-x,dy=e.getY()-y;
                        if(single&&Math.abs(dx)>=dp(48)&&Math.abs(dx)>Math.abs(dy)*1.35f)move(dx<0);
                        return true;
                    default:return true;
                }
            }
        });
        navState();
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
            List<Uri> results=new ArrayList<>();boolean success=false;
            try(Cursor cursor=CameraMedia.query(getContentResolver())){
                if(cursor!=null){while(cursor.moveToNext())results.add(CameraMedia.uri(cursor.getLong(0)));success=true;}
            }catch(Exception ignored){}
            final boolean ok=success;
            handler.post(()->{
                if(isDestroyed())return;loading=false;
                if(ok){
                    Uri previous=roll.current();
                    roll.replace(results,initial);initial=null;
                    navState();
                    if(!Objects.equals(previous,roll.current())||!Objects.equals(displayed,roll.current())||roll.current()==null)loadCurrent();
                }else if(roll.current()==null){status.setText("Couldn't load photos. Return to Camera and try again.");status.setVisibility(View.VISIBLE);}
                if(refreshAgain){refreshAgain=false;if(active)refresh();}
            });
        });
    }
    private void navState(){
        counter.setText(roll.size()==0?"":roll.number()+" / "+roll.size());
        newer.setEnabled(roll.hasNewer());newer.setAlpha(roll.hasNewer()?1f:.35f);
        older.setEnabled(roll.hasOlder());older.setAlpha(roll.hasOlder()?1f:.35f);
        photo.setContentDescription(roll.size()==0?"No photo":"Camera photo "+roll.number()+" of "+roll.size());
    }
    private void move(boolean nextOlder){
        if(nextOlder?roll.older():roll.newer()){navState();loadCurrent();}
    }
    private void loadCurrent(){
        final Uri requested=roll.current();final int token=++generation;
        if(pendingImage!=null)pendingImage.cancel(true);
        displayed=null;photo.setImageDrawable(null);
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
                if(result!=null){displayed=requested;photo.setImageBitmap(result);status.setVisibility(View.GONE);}
                else {status.setText("Photo unavailable\nSwipe to another photo.");status.setVisibility(View.VISIBLE);}
            });
        });
    }
}
