package com.classicfoo.camera;
final class MotionGateTest {
 static void yes(boolean ok){if(!ok)throw new AssertionError();}
 public static void main(String[] args){
   MotionGate g=new MotionGate();
   yes(!g.update(.1f,.2f,0)&&!g.moving());
   yes(!g.update(.22f,.2f,10)); yes(!g.update(.22f,.2f,90));
   yes(g.update(.22f,.2f,110)&&g.moving());
   yes(!g.update(.08f,.2f,120)); yes(!g.update(.08f,.2f,469));
   yes(g.update(.08f,.2f,470)&&!g.moving());
   yes(g.update(.5f,.2f,500)&&g.moving());
   g.reset();yes(!g.moving());
   yes(MotionGate.hud(true,true,false,false,false)==MotionGate.Hud.HIDDEN);
   yes(MotionGate.hud(true,true,false,false,true)==MotionGate.Hud.STEADIER);
   yes(MotionGate.hud(true,true,true,true,false)==MotionGate.Hud.HOLD);
   yes(MotionGate.hud(true,true,true,false,true)==MotionGate.Hud.HOLD_MOVING);
   yes(MotionGate.hud(true,true,false,true,true)==MotionGate.Hud.DONE);
   yes(MotionGate.hud(false,true,true,false,true)==MotionGate.Hud.HIDDEN);
   System.out.println("Motion gate and HUD state tests passed.");
 }
}
