package cn.local.jxda.assistant;

import android.content.Context;
import android.graphics.*;
import ai.onnxruntime.*;
import java.io.*;
import java.nio.FloatBuffer;
import java.util.*;
import org.json.JSONArray;

/** Bundled ddddocr pretrained model, entirely on-device. No school credentials enter it. */
final class MobileCaptcha {
    static OrtSession session;
    static String[] charset;
    static byte[] asset(Context c,String name) throws IOException {
        try(InputStream in=c.getAssets().open(name);ByteArrayOutputStream out=new ByteArrayOutputStream()) {
            byte[] bytes=new byte[8192];int n;while((n=in.read(bytes))>0)out.write(bytes,0,n);return out.toByteArray();
        }
    }
    static synchronized String recognize(Context c,byte[] image) throws Exception {
        if(image==null||image.length>262144)throw new IOException("captcha_size");
        if(session==null) {
            JSONArray chars=new JSONArray(new String(asset(c,"captcha-charset.json"),"UTF-8"));
            charset=new String[chars.length()];for(int i=0;i<charset.length;i++)charset[i]=chars.getString(i);
            try(OrtSession.SessionOptions options=new OrtSession.SessionOptions()) {
                options.setIntraOpNumThreads(2);options.setInterOpNumThreads(1);
                session=OrtEnvironment.getEnvironment().createSession(asset(c,"captcha-ddddocr.onnx"),options);
            }
        }
        Bitmap source=BitmapFactory.decodeByteArray(image,0,image.length);
        if(source==null||source.getHeight()<1)throw new IOException("captcha_image");
        int width=(int)(source.getWidth()*64.0/source.getHeight());
        if(width<16||width>1024){source.recycle();throw new IOException("captcha_dimensions");}
        Bitmap resized=Bitmap.createScaledBitmap(source,width,64,true);
        float[] input=new float[width*64];int[] pixels=new int[input.length];resized.getPixels(pixels,0,width,0,0,width,64);
        for(int i=0;i<input.length;i++) {
            int rgb=pixels[i];float gray=Math.round(.299f*Color.red(rgb)+.587f*Color.green(rgb)+.114f*Color.blue(rgb));
            input[i]=gray/127.5f-1f;
        }
        if(resized!=source)resized.recycle();source.recycle();
        try(OnnxTensor tensor=OnnxTensor.createTensor(OrtEnvironment.getEnvironment(),FloatBuffer.wrap(input),new long[]{1,1,64,width});
            OrtSession.Result output=session.run(Collections.singletonMap("input1",tensor))) {
            float[][][] logits=(float[][][])output.get(0).getValue();
            StringBuilder result=new StringBuilder();int previous=0;
            for(float[][] step:logits) {
                float[] scores=step[0];int best=0;
                for(int i=1;i<scores.length;i++)if(scores[i]>scores[best])best=i;
                if(best!=previous&&best!=0&&best<charset.length)result.append(charset[best]);
                previous=best;
            }
            return result.toString();
        }
    }
}
