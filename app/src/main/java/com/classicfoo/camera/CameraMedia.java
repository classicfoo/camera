package com.classicfoo.camera;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

final class CameraMedia {
    static final String PHOTO_PATH=Environment.DIRECTORY_DCIM+"/Classicfoo Camera";
    static final Uri COLLECTION=MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
    private CameraMedia(){}
    static Cursor query(ContentResolver resolver){
        // Only photos in this camera's folder, accessible under Android scoped storage.
        // A pending capture and a system-trashed photo must never appear in the roll.
        String where="("+MediaStore.Images.Media.RELATIVE_PATH+"=? OR "+MediaStore.Images.Media.RELATIVE_PATH+"=?) AND "+MediaStore.Images.Media.IS_PENDING+"=0";
        if(Build.VERSION.SDK_INT>=30)where+=" AND "+MediaStore.Images.Media.IS_TRASHED+"=0";
        return resolver.query(COLLECTION,new String[]{MediaStore.Images.Media._ID,MediaStore.Images.Media.DATE_TAKEN,MediaStore.Images.Media.DATE_ADDED},where,
            new String[]{PHOTO_PATH+"/",PHOTO_PATH},
            MediaStore.Images.Media.DATE_ADDED+" DESC, "+MediaStore.Images.Media._ID+" DESC");
    }
    static Uri uri(long id){return ContentUris.withAppendedId(COLLECTION,id);}
    static boolean openGallery(Context context){
        // Prefer Michael's standalone Gallery when installed. No new media permission
        // is needed: that app requests its own access to the full library.
        Intent preferred=context.getPackageManager().getLaunchIntentForPackage("com.classicfoo.gallery");
        if(preferred!=null)try{context.startActivity(preferred);return true;}catch(ActivityNotFoundException|SecurityException ignored){}
        Intent gallery=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_GALLERY);
        try{context.startActivity(gallery);return true;}catch(ActivityNotFoundException|SecurityException ignored){}
        try{context.startActivity(new Intent(Intent.ACTION_VIEW,COLLECTION));return true;}catch(ActivityNotFoundException|SecurityException ignored){}
        return false;
    }
}
