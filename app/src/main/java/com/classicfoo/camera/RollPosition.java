package com.classicfoo.camera;

import java.util.*;

final class RollPosition<T> {
    private List<T> items=Collections.emptyList();
    private int index=-1;
    T current(){return index<0?null:items.get(index);}
    int number(){return index+1;}
    int size(){return items.size();}
    boolean hasNewer(){return index>0;}
    boolean hasOlder(){return index>=0&&index<items.size()-1;}
    boolean newer(){if(!hasNewer())return false;index--;return true;}
    boolean older(){if(!hasOlder())return false;index++;return true;}
    // If the album changes, keep viewing the same photo when possible; if it
    // was deleted, the following older photo slides into its previous place.
    void replace(List<T> next,T preferred){
        T previous=current();
        int old=index;
        items=new ArrayList<>(next);
        if(items.isEmpty()){index=-1;return;}
        T keep=previous!=null?previous:preferred;
        int found=keep==null?-1:items.indexOf(keep);
        index=found>=0?found:Math.min(Math.max(old,0),items.size()-1);
    }
}
