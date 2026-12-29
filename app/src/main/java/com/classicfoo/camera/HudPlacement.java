package com.classicfoo.camera;

/** Fit-center image rectangle and upright HUD placement in a fixed-orientation view. */
final class HudPlacement {
    static final class Rect {
        final float left,top,right,bottom;
        Rect(float l,float t,float r,float b){left=l;top=t;right=r;bottom=b;}
        float width(){return right-left;}
        float height(){return bottom-top;}
    }
    static Rect fit(float vw,float vh,float iw,float ih){
        if(vw<=0||vh<=0||iw<=0||ih<=0)return new Rect(0,0,Math.max(0,vw),Math.max(0,vh));
        float s=Math.min(vw/iw,vh/ih),w=iw*s,h=ih*s;
        return new Rect((vw-w)/2,(vh-h)/2,(vw+w)/2,(vh+h)/2);
    }
    /** Android Surface rotation values 0,1,2,3; anchor at the physical top edge. */
    static float[] anchor(Rect box,float pillWidth,float pillHeight,int rotation,float margin){
        boolean sideways=(rotation&1)!=0;
        float halfW=(sideways?pillHeight:pillWidth)/2,halfH=(sideways?pillWidth:pillHeight)/2;
        float x=(box.left+box.right)/2,y=(box.top+box.bottom)/2;
        switch(rotation){
            case 1:x=box.right-margin-halfW;break;
            case 2:y=box.bottom-margin-halfH;break;
            case 3:x=box.left+margin+halfW;break;
            default:y=box.top+margin+halfH;break;
        }
        x=clampCenter(x,box.left,box.right,halfW);
        y=clampCenter(y,box.top,box.bottom,halfH);
        return new float[]{x-pillWidth/2,y-pillHeight/2};
    }
    private static float clampCenter(float c,float lo,float hi,float half){
        return hi-lo<2*half?(lo+hi)/2:Math.max(lo+half,Math.min(hi-half,c));
    }
}
