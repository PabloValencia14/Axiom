package org.readera.openreadera;

import android.app.Instrumentation;
import android.net.Uri;
import android.os.Bundle;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

public final class ElevenProviderProbe extends Instrumentation {
    private void browse() {
        Bundle report = new Bundle();
        java.util.concurrent.CountDownLatch end = new java.util.concurrent.CountDownLatch(1);
        android.media.browse.MediaBrowser[] ref = new android.media.browse.MediaBrowser[1];
        runOnMainSync(() -> {
            ref[0] = new android.media.browse.MediaBrowser(getTargetContext(),
                new android.content.ComponentName("io.elevenlabs.readerapp","io.elevenlabs.player.BackgroundPlayerService"),
                new android.media.browse.MediaBrowser.ConnectionCallback() {
                    public void onConnectionFailed(){report.putString("result","denied");end.countDown();}
                    public void onConnected(){
                        report.putString("result","connected");
                        ref[0].subscribe(ref[0].getRoot(),new android.media.browse.MediaBrowser.SubscriptionCallback(){
                            public void onChildrenLoaded(String parent, java.util.List<android.media.browse.MediaBrowser.MediaItem> items){
                                if(parent.equals(ref[0].getRoot())){
                                    for(android.media.browse.MediaBrowser.MediaItem m:items) if(m.isBrowsable()) ref[0].subscribe(m.getMediaId(),this);
                                    return;
                                }
                                report.putInt("children"+items.size(),items.size());
                                for(int i=0;i<Math.min(items.size(),10);i++){
                                    android.media.browse.MediaBrowser.MediaItem m=items.get(i);
                                    String title=String.valueOf(m.getDescription().getTitle());
                                    report.putString("item"+items.size()+"_"+i,(m.isPlayable()?"play ":"")+(m.isBrowsable()?"folder ":"")+title.substring(0,Math.min(title.length(),42)));
                                }
                                new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(end::countDown,1800);

                            }
                            public void onError(String parent){report.putString("result","error");end.countDown();}
                        });
                    }
                }, null);
            ref[0].connect();
        });
        try { end.await(12,java.util.concurrent.TimeUnit.SECONDS); } catch(Exception ignored) {}
        runOnMainSync(() -> ref[0].disconnect());
        finish(-1,report);
    }
    private boolean speech, library;
    @Override public void onCreate(Bundle args) { library = "true".equals(args.getString("library")); speech = "true".equals(args.getString("speech")); start(); }
    private void probe() {
        Bundle report = new Bundle();
        java.util.concurrent.LinkedBlockingQueue<Integer> init = new java.util.concurrent.LinkedBlockingQueue<>();
        android.speech.tts.TextToSpeech t = new android.speech.tts.TextToSpeech(getTargetContext(), init::offer, "io.elevenlabs.readerapp");
        try {
            report.putString("init", String.valueOf(init.poll(15, java.util.concurrent.TimeUnit.SECONDS)));
            report.putString("default", String.valueOf(t.getDefaultVoice()));
            java.util.Set<android.speech.tts.Voice> voices = t.getVoices();
            report.putInt("count", voices == null ? 0 : voices.size());
            if (voices != null) report.putString("voices", voices.stream().map(v -> v.getLocale()+"="+v.getName()).sorted().limit(14).collect(java.util.stream.Collectors.joining(", ")));
            java.util.concurrent.CountDownLatch end = new java.util.concurrent.CountDownLatch(1);
            t.setOnUtteranceProgressListener(new android.speech.tts.UtteranceProgressListener() {
                int bytes;
                public void onBeginSynthesis(String id,int rate,int format,int channels){ report.putString("format",rate+"/"+format+"/"+channels); }
                public void onAudioAvailable(String id,byte[] audio){bytes+=audio.length;report.putInt("bytes",bytes);}
                public void onStart(String id) { report.putString("start","yes"); }
                public void onDone(String id) { report.putString("done","yes"); end.countDown(); }
                public void onError(String id) { report.putString("error","yes"); end.countDown(); }
                public void onError(String id,int e) { report.putInt("errorCode",e); end.countDown(); }
                public void onRangeStart(String id,int start,int last,int frame){report.putInt("range",start);android.util.Log.i("AxiomTiming",start+" "+frame+" "+bytes);}
            });
            report.putInt("lang",t.setLanguage(new java.util.Locale("es","ES")));
            report.putString("current",String.valueOf(t.getVoice()));
            File tmp = File.createTempFile("probe",".wav",getTargetContext().getCacheDir());
            report.putInt("speak", t.synthesizeToFile("Hola, soy la voz de prueba de Axiom. Inés abrió el cuaderno y encontró el mapa.",new Bundle(),tmp,"test"));
            end.await(40,java.util.concurrent.TimeUnit.SECONDS); report.putLong("file",tmp.length()); tmp.delete();
        } catch(Exception e) { report.putString("failure",e.toString()); }
        finally { t.shutdown(); finish(-1,report); }
    }

    @Override public void onStart() {
        if (library) { browse(); return; }
        if (speech) { probe(); return; }
        Bundle report = new Bundle();
        File file = null;
        int code = 0;
        try {
            android.content.Context ctx = getTargetContext();
            File dir = new File(ctx.getCacheDir(), "eleven");
            dir.mkdirs();
            file = File.createTempFile("Prueba Axiom ", ".txt", dir);
            byte[] data = "Inés abrió el cuaderno. ¿Dónde estaba el mapa?".getBytes(StandardCharsets.UTF_8);
            try (FileOutputStream stream = new FileOutputStream(file)) { stream.write(data); }
            Uri uri = new Uri.Builder().scheme("content").authority(ctx.getPackageName()+".narration")
                .appendPath("narration").appendPath(file.getName()).build();
            if (!"text/plain".equals(ctx.getContentResolver().getType(uri))) throw new Exception("MIME");
            try (InputStream input = ctx.getContentResolver().openInputStream(uri)) {
                byte[] copy = new byte[data.length];
                new java.io.DataInputStream(input).readFully(copy);
                if (!Arrays.equals(copy, data)) throw new Exception("UTF-8");
            }
            try {
                ctx.getContentResolver().openInputStream(uri.buildUpon().path("/narration/../private.txt").build()).close();
                throw new Exception("Scope");
            } catch (SecurityException expected) { }
            report.putString("provider", "OK");
            code = -1;
        } catch (Exception e) { report.putString("provider", e.toString()); }
        finally { if (file != null) file.delete(); }
        finish(code, report);
    }
}
