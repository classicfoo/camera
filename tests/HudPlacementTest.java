package com.classicfoo.camera;
final class HudPlacementTest {
 static void close(float a,float b){if(Math.abs(a-b)>.01)throw new AssertionError(a+" != "+b);}
 public static void main(String[] args){
   // Screenshot: 945px wide, preview container 1412px high; 4:3 sensor rotated to portrait.
   HudPlacement.Rect b=HudPlacement.fit(945,1412,3,4);
   close(b.top,76);close(b.bottom,1336);
   float[] p=HudPlacement.anchor(b,340,108,0,40);
   close(p[1],116);close(p[0],302.5f);
   float[] right=HudPlacement.anchor(b,340,108,1,40);
   close(right[0]+170+54,905);close(right[1]+54,706);
   float[] left=HudPlacement.anchor(b,340,108,3,40);
   close(left[0]+170-54,40);close(left[1]+54,706);
   float[] bottom=HudPlacement.anchor(b,340,108,2,40);
   close(bottom[1]+108,1296);
   HudPlacement.Rect lateral=HudPlacement.fit(400,300,3,4);close(lateral.left,87.5f);close(lateral.right,312.5f);
   System.out.println("Fit-center and rotation HUD placement tests passed.");
 }
}
