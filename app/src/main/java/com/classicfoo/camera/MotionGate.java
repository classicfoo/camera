package com.classicfoo.camera;

/** A heuristic movement warning, not a prediction of the photo's sharpness. */
final class MotionGate {
    private long highSince=-1, lowSince=-1;
    private boolean moving;
    boolean moving(){return moving;}
    void reset(){highSince=-1;lowSince=-1;moving=false;}
    boolean update(float magnitude,float threshold,long nowMs){
        boolean before=moving;
        if(!moving){
            if(magnitude>=threshold){
                if(highSince<0)highSince=nowMs;
                if(magnitude>=threshold*2f||nowMs-highSince>=100){moving=true;lowSince=-1;}
            }else highSince=-1;
        }else{
            if(magnitude<=threshold*.6f){
                if(lowSince<0)lowSince=nowMs;
                if(nowMs-lowSince>=350){moving=false;highSince=-1;}
            }else lowSince=-1;
        }
        return before!=moving;
    }
    enum Hud { HIDDEN, STEADIER, HOLD, HOLD_MOVING, DONE }
    static Hud hud(boolean active,boolean ready,boolean capturing,boolean done,boolean moving){
        if(!active)return Hud.HIDDEN;
        if(capturing)return moving?Hud.HOLD_MOVING:Hud.HOLD;
        if(done)return Hud.DONE;
        return ready&&moving?Hud.STEADIER:Hud.HIDDEN;
    }
}
