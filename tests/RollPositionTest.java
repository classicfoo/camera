package com.classicfoo.camera;
import java.util.List;
import java.util.Objects;
final class RollPositionTest {
    static void check(boolean condition){if(!condition)throw new AssertionError();}
    static void eq(Object a,Object b){if(!Objects.equals(a,b))throw new AssertionError(a+" != "+b);}
    public static void main(String[] args){
        RollPosition<String> roll=new RollPosition<>();
        roll.replace(List.of(),null);eq(roll.current(),null);eq(roll.number(),0);check(!roll.newer()&&!roll.older());
        roll.replace(List.of("newest","middle","oldest"),null);
        eq(roll.current(),"newest");eq(roll.number(),1);eq(roll.size(),3);check(!roll.newer());
        check(roll.older());eq(roll.current(),"middle");eq(roll.number(),2);
        check(roll.older());eq(roll.current(),"oldest");check(!roll.older());
        check(roll.newer());eq(roll.current(),"middle");
        roll.replace(List.of("newer","newest","middle","oldest"),null);
        eq(roll.current(),"middle");eq(roll.number(),3);
        // If middle is removed, the adjacent older image slides into its slot.
        roll.replace(List.of("newer","newest","oldest"),null);eq(roll.current(),"oldest");
        // Removing the final photo in the roll falls back to the preceding one.
        roll.replace(List.of("newer","newest"),null);eq(roll.current(),"newest");check(!roll.older());
        RollPosition<String> recreated=new RollPosition<>();recreated.replace(List.of("a","b","c"),"b");eq(recreated.current(),"b");
        recreated.replace(List.of(),null);eq(recreated.current(),null);
        System.out.println("Camera roll navigation, boundary, deletion, new-photo and restore tests passed.");
    }
}
