package ee.olesub.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.view.MotionEvent;
import android.provider.MediaStore;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import com.google.mlkit.nl.translate.Translation;
import com.google.mlkit.nl.translate.Translator;
import com.google.mlkit.nl.translate.TranslatorOptions;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;
import org.json.JSONArray;
import org.json.JSONObject;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Date;
import java.util.Locale;

public class MainActivity extends Activity {
    private static final int REQ_AUDIO=41, REQ_CAMERA=42, REQ_GALLERY=43;
    private LinearLayout root, etBox, ruBox;
    private ScrollView etScroll, ruScroll;
    private final Handler scrollHandler=new Handler();
    private final Handler speechHandler=new Handler();
    private final Runnable retryRecognition=()->restartSessionIfActive();
    private boolean autoFollow=true;
    private final Runnable resumeAutoScroll=()->{autoFollow=true;scrollToLatest();};
    private TextView etText, ruText, status, historyButton, etHeading, ruHeading;
    private Button startButton;
    private SpeechRecognizer recognizer;
    private Translator etToRu, ruToEt;
    private boolean listening=false, sessionActive=false, reverse=false, etReady=false, ruReady=false, currentSaved=false;
    private String previewOriginal="";
    private final ArrayList<String> originals=new ArrayList<>(), translations=new ArrayList<>();
    private final HashMap<String,String> translationCache=new HashMap<>();
    private int page=0;
    private static final int PAGE_SIZE=8;
    private SharedPreferences prefs;
    private JSONArray history=new JSONArray();
    private String currentStarted="";
    private TextRecognizer textRecognizer;

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        prefs=getSharedPreferences("babushka_2027_history",MODE_PRIVATE);
        loadHistory();
        textRecognizer=TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
        buildScreen();
        setupTranslators();
    }
    private int dp(float v){return (int)(v*getResources().getDisplayMetrics().density+0.5f);}
    private TextView label(String s,int size,boolean bold){
        TextView t=new TextView(this); t.setText(s); t.setTextColor(Color.BLACK); t.setTextSize(size);
        if(bold)t.setTypeface(null,1); return t;
    }
    private void buildScreen(){
        root=new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(0xFFFFFBFF);
        root.setPadding(dp(8),dp(3),dp(8),dp(3)); root.setSoundEffectsEnabled(false); setContentView(root);
        LinearLayout header=new LinearLayout(this); header.setGravity(Gravity.CENTER_VERTICAL);
        header.setGravity(Gravity.END);
        historyButton=label("История",12,true); historyButton.setTextColor(0xFF7651A8); historyButton.setSoundEffectsEnabled(false); historyButton.setPadding(dp(10),0,dp(4),0);
        historyButton.setOnClickListener(v->showHistory()); header.addView(historyButton); root.addView(header,new LinearLayout.LayoutParams(-1,dp(25)));

        etBox=new LinearLayout(this); etBox.setOrientation(LinearLayout.VERTICAL); etBox.setPadding(dp(5),dp(4),dp(5),dp(4));
        etHeading=label("АНГЛИЙСКИЙ ОРИГИНАЛ",10,true); etBox.addView(etHeading);
        etScroll=new ScrollView(this); etScroll.setSmoothScrollingEnabled(true); etScroll.setSoundEffectsEnabled(false); etText=label("",16,false); etText.setLineSpacing(dp(2),1f); etScroll.addView(etText);
        etBox.addView(etScroll,new LinearLayout.LayoutParams(-1,0,1)); root.addView(etBox,new LinearLayout.LayoutParams(-1,0,1));
        ruBox=new LinearLayout(this); ruBox.setOrientation(LinearLayout.VERTICAL); ruBox.setPadding(dp(5),dp(4),dp(5),dp(4));
        ruHeading=label("РУССКИЙ ПЕРЕВОД",10,true); ruBox.addView(ruHeading);
        ruScroll=new ScrollView(this); ruScroll.setSmoothScrollingEnabled(true); ruScroll.setSoundEffectsEnabled(false); ruText=label("",16,false); ruText.setLineSpacing(dp(2),1f); ruScroll.addView(ruText);
        ruBox.addView(ruScroll,new LinearLayout.LayoutParams(-1,0,1)); root.addView(ruBox,new LinearLayout.LayoutParams(-1,0,1));
        View divider=new View(this); divider.setBackgroundColor(0xFFBDBDBD);
        LinearLayout.LayoutParams dividerParams=new LinearLayout.LayoutParams(-1,dp(1));
        dividerParams.setMargins(dp(2),dp(3),dp(2),dp(5)); root.addView(divider,dividerParams);

        status=label("Нажми «НАЧАТЬ», чтобы начать",10,false); status.setGravity(Gravity.CENTER);
        root.addView(status,new LinearLayout.LayoutParams(-1,dp(20)));
        LinearLayout bar=new LinearLayout(this); bar.setGravity(Gravity.CENTER_VERTICAL); bar.setPadding(0,0,0,0);
        LinearLayout left=new LinearLayout(this); left.setOrientation(LinearLayout.VERTICAL); left.setGravity(Gravity.CENTER);
        left.addView(iconButton("▧","Сделать фото",()->takePhoto()),new LinearLayout.LayoutParams(dp(48),dp(44)));
        left.addView(iconButton("▣","Загрузить фото",()->chooseGallery()),new LinearLayout.LayoutParams(dp(48),dp(44)));
        bar.addView(left);
        startButton=new Button(this); startButton.setText("▶ НАЧАТЬ"); startButton.setTextSize(13);
        startButton.setAllCaps(false); startButton.setPadding(dp(5),0,dp(5),0);
        styleControl(startButton,0xFFEADCFB,0xFFB99ADF); startButton.setTextColor(0xFF56377F);
        startButton.setSoundEffectsEnabled(false); startButton.setOnClickListener(v->startNewDialog());
        LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(0,dp(88),1); sp.setMargins(dp(5),0,dp(5),0);
        bar.addView(startButton,sp);
        LinearLayout right=new LinearLayout(this); right.setOrientation(LinearLayout.VERTICAL); right.setGravity(Gravity.CENTER);
        right.addView(iconButton("⇄","Реверс",()->toggleReverse()),new LinearLayout.LayoutParams(dp(48),dp(44)));
        right.addView(iconButton("▤","Распознать текст",()->chooseImage()),new LinearLayout.LayoutParams(dp(48),dp(44)));
        bar.addView(right);
        root.addView(bar);
        installScrollControl(etScroll); installScrollControl(ruScroll);
        updatePage();
    }
    private void styleControl(Button b,int fill,int border){
        GradientDrawable bg=new GradientDrawable(); bg.setColor(fill); bg.setCornerRadius(dp(13));
        bg.setStroke(dp(2),border); b.setBackground(bg); b.setTextColor(Color.BLACK);
        b.setElevation(0); b.setSoundEffectsEnabled(false);
    }
    private Button arrow(String glyph,Runnable action){
        Button b=new Button(this); b.setText(glyph); b.setTextSize(25); b.setAllCaps(false); b.setPadding(0,0,0,0);
        b.setMinWidth(0); b.setMinimumWidth(0); b.setSoundEffectsEnabled(false); b.setOnClickListener(v->action.run()); return b;
    }
    private Button iconButton(String glyph,String description,Runnable action){
        Button b=new Button(this); b.setText(glyph); b.setTextSize(21); b.setAllCaps(false); b.setPadding(0,0,0,0);
        b.setMinWidth(0); b.setMinimumWidth(0); b.setContentDescription(description);
        styleControl(b,0xFFF0E8FF,0xFFCDB5EB); b.setTextColor(0xFF67458F);
        if("⇄".equals(glyph)||"▤".equals(glyph)){styleControl(b,0xFFF8E8F4,0xFFE2B8D7); b.setTextColor(0xFF815078);}
        b.setOnClickListener(v->action.run()); return b;
    }
    private void setupTranslators(){
        TranslatorOptions a=new TranslatorOptions.Builder().setSourceLanguage("en").setTargetLanguage("ru").build();
        TranslatorOptions b=new TranslatorOptions.Builder().setSourceLanguage("ru").setTargetLanguage("en").build();
        etToRu=Translation.getClient(a); ruToEt=Translation.getClient(b);
        etToRu.downloadModelIfNeeded().addOnSuccessListener(v->{etReady=true;updateReadyStatus();}).addOnFailureListener(e->status.setText("Не удалось загрузить модель EN–RU."));
        ruToEt.downloadModelIfNeeded().addOnSuccessListener(v->{ruReady=true;updateReadyStatus();}).addOnFailureListener(e->status.setText("Не удалось загрузить модель RU–EN."));
    }
    private void updateReadyStatus(){if((reverse&&ruReady)||(!reverse&&etReady))status.setText("Перевод готов. Нажми «НАЧАТЬ».");}
    private Translator activeTranslator(){return reverse?ruToEt:etToRu;}
    private boolean activeReady(){return reverse?ruReady:etReady;}
    private String sourceTag(){return reverse?"ru-RU":"en-US";}
    private void toggleReverse(){
        if(listening)stopListening();
        reverse=!reverse; updateHeadings(); originals.clear(); translations.clear(); previewOriginal=""; page=0; updatePage();
        status.setText(reverse?"Режим: русский → английский":"Режим: английский → русский");
    }
    private void updateHeadings(){
        etHeading.setText(reverse?"РУССКИЙ ОРИГИНАЛ":"АНГЛИЙСКИЙ ОРИГИНАЛ");
        ruHeading.setText(reverse?"АНГЛИЙСКИЙ ПЕРЕВОД":"РУССКИЙ ПЕРЕВОД");
    }
    private void startNewDialog(){
        if(sessionActive){stopListening();return;}
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},REQ_AUDIO);return;
        }
        speechHandler.removeCallbacks(retryRecognition); saveCurrentDialog(); originals.clear(); translations.clear(); previewOriginal=""; page=0; currentSaved=false;
        currentStarted=new SimpleDateFormat("dd.MM.yyyy HH:mm",Locale.getDefault()).format(new Date());
        updatePage(); startButton.setText("■ СТОП"); sessionActive=true; startListening();
    }
    private void restartSessionIfActive(){if(sessionActive)startListening();}
    private void startListening(){
        if(!SpeechRecognizer.isRecognitionAvailable(this)){sessionActive=false;listening=false;status.setText("Распознавание речи недоступно.");startButton.setText("▶ НАЧАТЬ");return;}
        if(recognizer!=null)recognizer.destroy();
        recognizer=SpeechRecognizer.createSpeechRecognizer(this);
        recognizer.setRecognitionListener(new RecognitionListener(){
            public void onReadyForSpeech(Bundle p){listening=true;status.setText(reverse?"Слушаю русскую речь…":"Слушаю английскую речь…");}
            public void onBeginningOfSpeech(){} public void onRmsChanged(float r){} public void onBufferReceived(byte[] b){}
            public void onEndOfSpeech(){listening=false;}
            public void onError(int e){listening=false;if(sessionActive){status.setText("Связь с распознаванием прервалась. Продолжаю слушать…");speechHandler.removeCallbacks(retryRecognition);speechHandler.postDelayed(retryRecognition,700);}else{if(startButton!=null)startButton.setText("▶ НАЧАТЬ");status.setText("Распознавание остановлено.");}}
            public void onResults(Bundle b){handleSpeech(b,false);if(sessionActive){speechHandler.removeCallbacks(retryRecognition);speechHandler.postDelayed(retryRecognition,250);}}
            public void onPartialResults(Bundle b){handleSpeech(b,true);} public void onEvent(int t,Bundle p){}
        });
        launchRecognizer();
    }
    private Intent speechIntent(){
        return new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
          .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
          .putExtra(RecognizerIntent.EXTRA_LANGUAGE,sourceTag())
          .putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE,sourceTag())
          .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS,true).putExtra(RecognizerIntent.EXTRA_MAX_RESULTS,1);
    }
    private void launchRecognizer(){try{if(recognizer!=null)recognizer.startListening(speechIntent());}catch(Exception e){if(sessionActive){status.setText("Перезапускаю распознавание…");speechHandler.removeCallbacks(retryRecognition);speechHandler.postDelayed(retryRecognition,1000);}}}
    private void restartListening(){if(recognizer!=null&&!listening)try{recognizer.startListening(speechIntent());}catch(Exception ignored){}}
    private void handleSpeech(Bundle b,boolean partial){
        ArrayList<String> m=b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);if(m==null||m.isEmpty())return;
        String phrase=m.get(0).trim();if(phrase.isEmpty())return;
        if(partial){
            previewOriginal=phrase; etText.setText(buildText(originals,phrase)); ruText.setText(buildText(translations,"Перевод…"));
            if(activeReady())activeTranslator().translate(phrase).addOnSuccessListener(t->{if(listening&&phrase.equals(previewOriginal)){ruText.setText(buildText(translations,t));if(autoFollow)scrollToLatest();}});
            return;
        }
        previewOriginal="";
        if(originals.isEmpty()||!originals.get(originals.size()-1).equals(phrase)){
            originals.add(phrase);translations.add("Перевод…");page=Math.max(0,(originals.size()-1)/PAGE_SIZE);
            int index=translations.size()-1;translatePhrase(phrase,index);updatePage();
        }
    }
    private void translatePhrase(String phrase,int index){
        String cacheKey=(reverse?"ru>":"en>")+phrase;
        if(translationCache.containsKey(cacheKey)){translations.set(index,translationCache.get(cacheKey));updatePage();return;}
        if(!activeReady()){translations.set(index,"Загрузка языковой модели…");updatePage();return;}
        activeTranslator().translate(phrase).addOnSuccessListener(t->{translationCache.put(cacheKey,t);if(index<translations.size()){translations.set(index,t);updatePage();}})
          .addOnFailureListener(e->{if(index<translations.size()){translations.set(index,"Перевод не получен");updatePage();}});
    }
    private String buildText(ArrayList<String> values,String preview){
        StringBuilder s=new StringBuilder();int from=page*PAGE_SIZE,to=Math.min(values.size(),from+PAGE_SIZE);
        for(int i=from;i<to;i++)s.append(values.get(i)).append("\n\n");
        if(preview!=null&&!preview.isEmpty()&&values.size()>=from&&values.size()<=to)s.append(preview);
        return s.toString();
    }
    private void stopListening(){
        listening=false;sessionActive=false;speechHandler.removeCallbacks(retryRecognition);if(recognizer!=null)recognizer.stopListening();startButton.setText("▶ НАЧАТЬ");
        status.setText("Диалог остановлен. Он сохранится автоматически.");saveCurrentDialog();
    }
    private void changePage(int d){int max=Math.max(0,(originals.size()-1)/PAGE_SIZE);page=Math.max(0,Math.min(max,page+d));updatePage();}
    private void updatePage(){
etText.setText(buildText(originals,previewOriginal));
ruText.setText(buildText(translations,previewOriginal.isEmpty()?"": "Перевод…"));
if(autoFollow) scrollToLatest();
}
private void installScrollControl(ScrollView view){
view.setOnTouchListener((v,event)->{
if(event.getAction()==MotionEvent.ACTION_DOWN || event.getAction()==MotionEvent.ACTION_MOVE){autoFollow=false;scrollHandler.removeCallbacks(resumeAutoScroll);}
else if(event.getAction()==MotionEvent.ACTION_UP || event.getAction()==MotionEvent.ACTION_CANCEL){scrollHandler.removeCallbacks(resumeAutoScroll);scrollHandler.postDelayed(resumeAutoScroll,5000);}
return false;
});
}
private void scrollToLatest(){
if(etScroll!=null) etScroll.post(()->etScroll.fullScroll(View.FOCUS_DOWN));
if(ruScroll!=null) ruScroll.post(()->ruScroll.fullScroll(View.FOCUS_DOWN));
}
    private void saveCurrentDialog(){
        if(originals.isEmpty()||currentSaved)return;
        try{
            JSONObject o=new JSONObject();o.put("date",currentStarted.isEmpty()?new SimpleDateFormat("dd.MM.yyyy HH:mm",Locale.getDefault()).format(new Date()):currentStarted);
            o.put("reverse",reverse);JSONArray a=new JSONArray(),b=new JSONArray();
            for(String s:originals)a.put(s);for(String s:translations)b.put(s);
            o.put("original",a);o.put("translation",b);
            JSONArray n=new JSONArray();n.put(o);for(int i=0;i<history.length();i++)n.put(history.getJSONObject(i));
            history=n;prefs.edit().putString("dialogs",history.toString()).apply();currentSaved=true;
        }catch(Exception ignored){}
    }
    private void loadHistory(){try{history=new JSONArray(prefs.getString("dialogs","[]"));}catch(Exception e){history=new JSONArray();}}
    private void showHistory(){
        if(history.length()==0){new AlertDialog.Builder(this).setMessage("Сохранённых диалогов пока нет.").setPositiveButton("OK",null).show();return;}
        String[] items=new String[history.length()];
        for(int i=0;i<history.length();i++){JSONObject o=history.optJSONObject(i);JSONArray a=o==null?null:o.optJSONArray("original");if(a==null&&o!=null)a=o.optJSONArray("et");items[i]=(o==null?"":o.optString("date"))+" · "+(a==null?0:a.length())+" фраз";}
        new AlertDialog.Builder(this).setTitle("История диалогов").setItems(items,(d,w)->showDialogActions(w)).setNegativeButton("Закрыть",null).show();
    }
    private void showDialogActions(int index){
        String[] actions={"Открыть","Удалить","Назад"};
        new AlertDialog.Builder(this).setTitle(itemsTitle(index)).setItems(actions,(d,w)->{
            if(w==0)openSavedDialog(index);
            else if(w==1)new AlertDialog.Builder(this).setMessage("Удалить этот диалог?").setNegativeButton("Отмена",null).setPositiveButton("Удалить",(a,b)->deleteDialog(index)).show();
        }).show();
    }
    private String itemsTitle(int i){JSONObject o=history.optJSONObject(i);return o==null?"Диалог":o.optString("date");}
    private void openSavedDialog(int index){
        if(listening)stopListening();JSONObject o=history.optJSONObject(index);if(o==null)return;
        reverse=o.optBoolean("reverse",false);updateHeadings();originals.clear();translations.clear();
        JSONArray a=o.optJSONArray("original"),b=o.optJSONArray("translation");
        if(a==null)a=o.optJSONArray("et");if(b==null)b=o.optJSONArray("ru");
        if(a!=null)for(int i=0;i<a.length();i++)originals.add(a.optString(i));
        if(b!=null)for(int i=0;i<b.length();i++)translations.add(b.optString(i));
        currentStarted=o.optString("date");currentSaved=true;page=0;updatePage();status.setText("Просмотр сохранённого диалога");
    }
    private void deleteDialog(int index){JSONArray n=new JSONArray();for(int i=0;i<history.length();i++)if(i!=index)n.put(history.optJSONObject(i));history=n;prefs.edit().putString("dialogs",history.toString()).apply();showHistory();}

    private void chooseImage(){
        new AlertDialog.Builder(this).setTitle("Распознать текст").setItems(new String[]{"Сделать фото","Загрузить изображение"},(d,w)->{if(w==0)takePhoto();else chooseGallery();}).show();
    }
    private void takePhoto(){try{Intent i=new Intent(MediaStore.ACTION_IMAGE_CAPTURE);if(i.resolveActivity(getPackageManager())!=null)startActivityForResult(i,REQ_CAMERA);else Toast.makeText(this,"Камера недоступна",Toast.LENGTH_SHORT).show();}catch(Exception e){Toast.makeText(this,"Не удалось открыть камеру",Toast.LENGTH_SHORT).show();}}
    private void chooseGallery(){Intent i=new Intent(Intent.ACTION_GET_CONTENT);i.setType("image/*");startActivityForResult(Intent.createChooser(i,"Выбрать изображение"),REQ_GALLERY);}
    @Override protected void onActivityResult(int requestCode,int resultCode,Intent data){
        super.onActivityResult(requestCode,resultCode,data);if(resultCode!=RESULT_OK||data==null)return;
        try{
            InputImage image;
            if(requestCode==REQ_CAMERA){Bundle extras=data.getExtras();Bitmap bitmap=extras==null?null:(Bitmap)extras.get("data");if(bitmap==null)return;image=InputImage.fromBitmap(bitmap,0);}
            else if(requestCode==REQ_GALLERY){Uri uri=data.getData();if(uri==null)return;image=InputImage.fromFilePath(this,uri);}
            else return;
            status.setText("Распознаю текст на изображении…");
            textRecognizer.process(image).addOnSuccessListener(result->{
                String text=result.getText().trim();if(text.isEmpty()){status.setText("Текст на изображении не найден.");return;}
                translateImageText(text);
            }).addOnFailureListener(e->status.setText("Не удалось распознать текст."));
        }catch(Exception e){status.setText("Не удалось открыть изображение.");}
    }
    private void translateImageText(String text){
        saveCurrentDialog();originals.clear();translations.clear();previewOriginal="";page=0;currentSaved=false;
        currentStarted=new SimpleDateFormat("dd.MM.yyyy HH:mm",Locale.getDefault()).format(new Date());
        originals.add(text);translations.add("Перевожу…");updatePage();
        if(!activeReady()){translations.set(0,"Модель перевода ещё загружается. Повтори позже.");updatePage();status.setText("Модель перевода не готова.");return;}
        activeTranslator().translate(text).addOnSuccessListener(t->{translations.set(0,t);updatePage();status.setText("Текст распознан и переведён.");saveCurrentDialog();})
          .addOnFailureListener(e->{translations.set(0,"Не удалось перевести текст.");updatePage();status.setText("Ошибка перевода.");});
    }
    @Override public void onRequestPermissionsResult(int r,String[] p,int[] g){
        super.onRequestPermissionsResult(r,p,g);if(r==REQ_AUDIO&&g.length>0&&g[0]==PackageManager.PERMISSION_GRANTED)startNewDialog();
        else if(r==REQ_AUDIO)status.setText("Разреши доступ к микрофону.");
    }
    @Override protected void onDestroy(){
        speechHandler.removeCallbacks(retryRecognition);if(recognizer!=null)recognizer.destroy();if(etToRu!=null)etToRu.close();if(ruToEt!=null)ruToEt.close();
        if(textRecognizer!=null)textRecognizer.close();scrollHandler.removeCallbacks(resumeAutoScroll);super.onDestroy();
    }
}
