// Only supply collaborators needed to run TakePhoto's file and callback logic on the JVM.
// No Android permissions, UI, MediaStore, real device codec, or Luban behavior is simulated.
import fs from 'node:fs';
import path from 'node:path';

export function writeFixtures(out, pkgName, legacy) {
    const sources = [];
    function stub(fqcn,body){
     const sep=fqcn.lastIndexOf('.'),pkg=fqcn.slice(0,sep);
     const file=path.join(out,fqcn.replaceAll('.','/')+'.java');
     fs.mkdirSync(path.dirname(file),{recursive:true});
     fs.writeFileSync(file,'package '+pkg+';\n'+body);
     sources.push(file);
    }
    const a=(k,v)=>stub('android.'+k,v),t=(k,v)=>stub(pkgName+'.'+k,v);
    a('app.Activity', `public class Activity extends android.content.Context {
    public static final int RESULT_OK=-1,RESULT_CANCELED=0;
    public boolean isFinishing(){return false;}
    public boolean isDestroyed(){return false;}
    public boolean isChangingConfigurations(){return false;}
    public android.content.Intent launched; public int launchedCode;
    public boolean rejectExternalCrop;
    public void startActivityForResult(android.content.Intent i,int n){
        if(rejectExternalCrop && i.output!=null && !i.internal)throw new SecurityException();
        launched=i;launchedCode=n;
    }
    public android.content.pm.PackageManager getPackageManager(){return new android.content.pm.PackageManager();}}`);
    if (!legacy) t('app.ProgressCleanup',`class ProgressCleanup {
    ProgressCleanup(android.app.Activity owner, Object fragment, Runnable release){}
    void unregister(){}}`);
    a('app.ProgressDialog',`public class ProgressDialog {
    public ProgressDialog(Activity a){}
    public void setTitle(String x){}
    public void setCancelable(boolean b){}
    public void show(){}
    public void dismiss(){}}`);
    a('content.Context',`public class Context {
    public java.io.File cache;
    public java.io.File getCacheDir(){return cache;}
    public String getPackageName(){return "tp.test";}
    public Context getApplicationContext(){return this;}
    public Context getResources(){return this;}
    public String getText(int i){return "";}
    public String getString(int i){return "";}
    public ContentResolver getContentResolver(){return new ContentResolver();}
    public java.io.File getExternalFilesDir(String s){return cache;}}`);
    a('content.pm.PackageManager',`public class PackageManager {
    public static final int MATCH_ALL=0, MATCH_DEFAULT_ONLY=65536;
    public static boolean hidden;
    public java.util.List queryIntentActivities(android.content.Intent i,int flag){return hidden?java.util.List.of():java.util.List.of("test");}}`);
    a('content.ActivityNotFoundException','public class ActivityNotFoundException extends RuntimeException {}');
    a('content.Intent',`public class Intent {
    public boolean internal;
    public android.net.Uri output;
    public java.util.ArrayList items;
    public android.net.Uri getData(){return null;}
    public <T>T getParcelableExtra(String k){return null;}
    public java.util.ArrayList getParcelableArrayListExtra(String k){return items;}}`);
    a('content.ContentResolver',`import android.net.Uri;
    public class ContentResolver {
    public static final String SCHEME_FILE="file",SCHEME_CONTENT="content";
    public String getType(Uri u){return null;}
    public android.database.Cursor query(Uri u,String[] p,String s,String[] sa,String so){return null;}
    public java.io.InputStream openInputStream(Uri u) throws java.io.FileNotFoundException{throw new java.io.FileNotFoundException();}}`);
    a('database.Cursor','public interface Cursor {boolean moveToFirst();int getColumnIndex(String s);String getString(int i);void close();}');
    a('provider.MediaStore','public class MediaStore {public static class Images {public static class Media {public static final String DATA="_data";}}}');
    a('net.Uri',`public class Uri {String path;
    public Uri(String p){path=p;}
    public String getScheme(){return "file";}
    public String getPath(){return path;}
    public String getAuthority(){return null;}
    public String toString(){return path;}
    public static Uri fromFile(java.io.File f){return new Uri(f.getAbsolutePath());}}`);
    a('webkit.MimeTypeMap',`public class MimeTypeMap {
    public static MimeTypeMap getSingleton(){return new MimeTypeMap();}
    public String getExtensionFromMimeType(String s){return null;}
    public static String getFileExtensionFromUrl(String s){
        String name=new java.io.File(s).getName();
        int dot=name.lastIndexOf('.');
        return dot<0 ? "" : name.substring(dot+1);
    }}`);
    a('os.Build',`public class Build {
    public static String MANUFACTURER="test";
    public static class VERSION {
    public static final int SDK_INT=27;
    public static final String RELEASE="fake";}}`);
    a('os.Environment',`public class Environment {
    public static String DIRECTORY_PICTURES="pics";
    public static java.io.File getExternalStorageDirectory(){throw new UnsupportedOperationException();}}`);
    a('os.Bundle',`public class Bundle extends java.util.HashMap<String,Object>{
    public Bundle getBundle(String s){return (Bundle)get(s);}
    public void putBundle(String s,Bundle b){put(s,b);}
    public <T>java.util.ArrayList<T> getParcelableArrayList(String s){return (java.util.ArrayList<T>)get(s);}
    public void putParcelableArrayList(String s,java.util.ArrayList<?> items){put(s,items);}
    public <T>T getParcelable(String s){return (T)get(s);}
    public Object getSerializable(String s){return get(s);}
    public boolean getBoolean(String s){return Boolean.TRUE.equals(get(s));}
    public int getInt(String s){return (int)getOrDefault(s,0);}
    public void putInt(String s,int v){put(s,v);}
    public void putBoolean(String s,boolean v){put(s,v);}
    public void putParcelable(String s,Object v){put(s,v);}
    public void putSerializable(String s,Object v){put(s,v);}}`);
    a('os.Looper','public class Looper {public static Looper getMainLooper(){return new Looper();}}');
    a('os.Handler','public class Handler {public Handler(){} public Handler(Looper l){} public void post(Runnable r){r.run();}}');
    stub(legacy ? 'android.support.v4.app.Fragment' : 'androidx.fragment.app.Fragment',`public class Fragment {
    public android.app.Activity getActivity(){return null;}
    public void startActivityForResult(android.content.Intent i,int n){}}`);
    stub(legacy ? 'android.support.v4.content.FileProvider' : 'androidx.core.content.FileProvider',`public class FileProvider {
    public static android.net.Uri getUriForFile(android.content.Context c,String s,java.io.File f){return android.net.Uri.fromFile(f);}}`);
    a('text.TextUtils',`public class TextUtils {
    public static boolean isEmpty(String s){return s==null||s.isEmpty();}
    public static boolean equals(String a,String b){return java.util.Objects.equals(a,b);}}`);
    a('util.Log',`public class Log {
    public static final int ERROR=1;
    public static void i(String s,String m){}
    public static void e(String s,String m){}
    public static void w(String s,String m){}
    public static boolean isLoggable(String s,int n){return false;}}`);
    a('widget.Toast',`public class Toast {
    public static int LENGTH_SHORT=0;
    public static Toast makeText(android.content.Context c,CharSequence s,int t){return new Toast();}
    public void show(){}}`);
    // Orientation and reflection are tested on Android with real EXIF files.
    stub('androidx.exifinterface.media.ExifInterface',`public class ExifInterface {
        public ExifInterface(String path) throws java.io.IOException {}
        public boolean isFlipped(){return false;} public int getRotationDegrees(){return 0;}}`);
    a('graphics.Matrix',`public class Matrix {public void setScale(float x,float y){} public void postRotate(float a){}}`);
    a('graphics.BitmapFactory',`import javax.imageio.ImageIO;
    public class BitmapFactory {
    public static class Options {
    public boolean inJustDecodeBounds,inPurgeable,inInputShareable;
    public int outWidth,outHeight,inSampleSize;
    public String outMimeType;public Bitmap.Config inPreferredConfig;}
    public static Bitmap decodeFile(String s){return decodeFile(s,new Options());}
    public static Bitmap decodeFile(String s,Options o){
        try(var in=ImageIO.createImageInputStream(new java.io.File(s))){
            var reader=ImageIO.getImageReaders(in).next();
            try{
                reader.setInput(in);
                o.outMimeType=reader.getOriginatingProvider().getMIMETypes()[0];
                o.outWidth=reader.getWidth(0);
                o.outHeight=reader.getHeight(0);
                return o.inJustDecodeBounds?null:new Bitmap(reader.read(0));
            }finally{reader.dispose();}
        }catch(Exception e){return null;}
    }}`);
    a('graphics.Bitmap',`import javax.imageio.*;import java.io.*;
    public class Bitmap {
     public static Bitmap createBitmap(Bitmap b,int x,int y,int w,int h,Matrix m,boolean filter){return b;}
     public enum Config{ARGB_8888} public enum CompressFormat{JPEG,PNG}
     java.awt.image.BufferedImage im;public Bitmap(java.awt.image.BufferedImage im){this.im=im;}
     public int getWidth(){return im.getWidth();}
     public int getHeight(){return im.getHeight();}
     public boolean hasAlpha(){return im.getColorModel().hasAlpha();}
     public void getPixels(int[] data,int start,int stride,int x,int y,int w,int h){im.getRGB(x,y,w,h,data,start,stride);}
     public void recycle(){im.flush();}
     public boolean compress(CompressFormat f,int q,OutputStream out){
     if(f==CompressFormat.PNG){try{return ImageIO.write(im,"png",out);}catch(IOException e){return false;}}
     var w=ImageIO.getImageWritersByFormatName("jpg").next();
     try(var temp=new ByteArrayOutputStream();var os=ImageIO.createImageOutputStream(temp)){
     w.setOutput(os);var p=w.getDefaultWriteParam();p.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);p.setCompressionQuality(q/100f);w.write(null,new IIOImage(im,null,null),p);os.flush();out.write(temp.toByteArray());return true;
     }catch(IOException e){throw new RuntimeException(e);}finally{w.dispose();}
     }
    }`);
    stub('com.darsh.multipleimageselect.helpers.Constants','public class Constants {public static final String INTENT_EXTRA_IMAGES="imgs";}');
    stub('com.darsh.multipleimageselect.models.Image','public class Image {public String path; public Image(String p){path=p;}}');
    stub('com.soundcloud.android.crop.Crop',`public class Crop {
    public static final int REQUEST_CROP=3000;
    public static Crop of(Object... v){return new Crop();}
    public Crop asSquare(){return this;}
    public Crop withAspect(int x,int y){return this;}
    public Crop withMaxSize(int x,int y){return this;}
    public void start(Object... args){}}`);
    t('R',`public class R {
    public static class string {
    public static int tip_type_not_image,tip_compress,tip_compress_failed,msg_compress_failed,msg_missing_image,msg_crop_failed,msg_crop_canceled,tip_no_camera,tip_tips;}}`);
    t('permission.PermissionManager','public class PermissionManager {public enum TPermissionType{WAIT,GRANTED}}');
    t('uitl.SystemPicker',`public class SystemPicker {
    public static final int REQUEST=1009;
    public interface Listener { void ready(java.util.ArrayList<java.io.File> files); }
    public static android.content.Intent create(Object... args){return new android.content.Intent();}
    public static void copyForCrop(Object a,android.net.Uri source,Listener callback){throw new UnsupportedOperationException();}
    public static java.util.ArrayList<android.net.Uri> selection(android.content.Intent result,int limit){
        var uris=new java.util.ArrayList<android.net.Uri>();
        if(result.items!=null)for(Object item:result.items){
            uris.add(android.net.Uri.fromFile(new java.io.File(((com.darsh.multipleimageselect.models.Image)item).path)));
        }
        return uris.isEmpty() || uris.size()>limit ? null : uris;
    }
    public static void copySelection(Object a,java.util.ArrayList<android.net.Uri> uris,boolean correct,Listener callback){
        copySelection(a,uris,callback);
    }
    public static void copySelection(Object a,java.util.ArrayList<android.net.Uri> uris,Listener callback){
        var files=new java.util.ArrayList<java.io.File>();
        for(android.net.Uri uri:uris)files.add(new java.io.File(uri.getPath()));
        callback.ready(files);
    }
    }`);
    t('uitl.ImageRotateUtil',`public class ImageRotateUtil {
    public static ImageRotateUtil of(){return new ImageRotateUtil();}
    public android.net.Uri correctImage(Object...args) ${legacy ? '' : 'throws '+pkgName+'.model.TException'}{throw new UnsupportedOperationException();}}`);
    t('uitl.IntentUtils',`import android.content.Intent; public class IntentUtils {
    public static Intent getBuiltInCropIntent(Object a,android.net.Uri i,android.net.Uri o,Object c){Intent intent=getCropIntentWithOtherApp(i,o,c);intent.internal=true;return intent;}
    public static boolean grantCropOutput(Object...args){return true;}
    public static void revokeCropGrant(Object...args){}
    public static void revokeCropOutput(Object...args){}
    public static Intent getCropIntentWithOtherApp(android.net.Uri input,android.net.Uri output,Object options){
        Intent intent = new Intent(); intent.output = output; return intent;
    }`+['getPickMultipleIntent','getCaptureIntent','getPickIntentWithDocuments','getPickIntentWithGallery'].map(n=>'public static Intent '+n+'(Object...args){return new Intent();}').join('')+'}');
    t('compress.CompressWithLuBan',`public class CompressWithLuBan implements CompressImage {
    public CompressWithLuBan(Object...v){throw new UnsupportedOperationException();}
    public void compress(){throw new UnsupportedOperationException();}}`);
    return sources;
}
