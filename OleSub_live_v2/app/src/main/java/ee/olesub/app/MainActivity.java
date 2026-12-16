package ee.olesub.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Bundle;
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
import org.json.JSONArray;
import org.json.JSONObject;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;
import com.google.mlkit.nl.translate.Translation;
import com.google.mlkit.nl.translate.Translator;
import com.google.mlkit.nl.translate.TranslatorOptions;

public class MainActivity extends Activity {
    private static final int REQ_AUDIO = 41;
    private LinearLayout root, etBox, ruBox, controls;
    private TextView etText, ruText, status, historyButton;
    private Button startButton;
    private SpeechRecognizer recognizer;
    private Translator translator;
    private boolean listening = false, translatorReady = false, currentSaved = false;
    private final ArrayList<String> estonian = new ArrayList<>();
    private final ArrayList<String> russian = new ArrayList<>();
    private final ArrayList<String> pending = new ArrayList<>();
    private int page = 0;
    private static final int PAGE_SIZE = 8;
    private SharedPreferences prefs;
    private JSONArray history = new JSONArray();
    private String currentStarted = "";

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("ole_sub_history", MODE_PRIVATE);
        loadHistory();
        buildScreen();
        setupTranslator();
    }

    private int dp(float v) { return (int)(v * getResources().getDisplayMetrics().density + 0.5f); }
    private TextView label(String s, int size, boolean bold) {
        TextView t = new TextView(this); t.setText(s); t.setTextColor(Color.BLACK);
        t.setTextSize(size); if (bold) t.setTypeface(null, 1); return t;
    }
    private void buildScreen() {
        root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(Color.WHITE);
        root.setPadding(dp(14), dp(8), dp(14), dp(8)); setContentView(root);
        LinearLayout header = new LinearLayout(this); header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = label("OLE SUB", 19, true); header.addView(title, new LinearLayout.LayoutParams(0, dp(42), 1));
        historyButton = label("История диалогов", 13, false); historyButton.setOnClickListener(v -> showHistory()); header.addView(historyButton);
        root.addView(header);
        etBox = new LinearLayout(this); etBox.setOrientation(LinearLayout.VERTICAL); etBox.setPadding(dp(5),dp(5),dp(5),dp(5));
        etBox.addView(label("ЭСТОНСКИЙ", 11, true));
        ScrollView etScroll = new ScrollView(this); etText = label("", 16, false); etText.setLineSpacing(dp(2),1f); etScroll.addView(etText);
        etBox.addView(etScroll, new LinearLayout.LayoutParams(-1,0,1));
        root.addView(etBox, new LinearLayout.LayoutParams(-1,0,1));
        View line = new View(this); line.setBackgroundColor(0xFFBBBBBB); root.addView(line,new LinearLayout.LayoutParams(-1,dp(1)));
        ruBox = new LinearLayout(this); ruBox.setOrientation(LinearLayout.VERTICAL); ruBox.setPadding(dp(5),dp(5),dp(5),dp(5));
        ruBox.addView(label("РУССКИЙ ПЕРЕВОД", 11, true));
        ScrollView ruScroll = new ScrollView(this); ruText = label("", 16, false); ruText.setLineSpacing(dp(2),1f); ruScroll.addView(ruText);
        ruBox.addView(ruScroll,new LinearLayout.LayoutParams(-1,0,1));
        root.addView(ruBox,new LinearLayout.LayoutParams(-1,0,1));
        status = label("Нажми «НАЧАТЬ», чтобы создать диалог", 11, false); status.setGravity(Gravity.CENTER);
        root.addView(status,new LinearLayout.LayoutParams(-1,dp(28)));
        controls = new LinearLayout(this); controls.setGravity(Gravity.CENTER); controls.setPadding(0,dp(4),0,dp(4));
        Button back = new Button(this); back.setText("‹"); back.setTextSize(24); back.setOnClickListener(v -> changePage(-1));
        Button forward = new Button(this); forward.setText("›"); forward.setTextSize(24); forward.setOnClickListener(v -> changePage(1));
        startButton = new Button(this); startButton.setText("▶ НАЧАТЬ"); startButton.setOnClickListener(v -> startNewDialog());
        controls.addView(back,new LinearLayout.LayoutParams(dp(64),dp(52)));
        controls.addView(startButton,new LinearLayout.LayoutParams(0,dp(52),1));
        controls.addView(forward,new LinearLayout.LayoutParams(dp(64),dp(52)));
        root.addView(controls);
        updatePage();
    }

    private void setupTranslator() {
        TranslatorOptions options = new TranslatorOptions.Builder().setSourceLanguage("et").setTargetLanguage("ru").build();
        translator = Translation.getClient(options);
        translator.downloadModelIfNeeded().addOnSuccessListener(v -> { translatorReady = true; status.setText("Перевод готов. Нажми «НАЧАТЬ»."); translatePending(); })
          .addOnFailureListener(e -> status.setText("Для перевода нужен интернет и загрузка языковой модели."));
    }

    private void startNewDialog() {
        if (listening) { stopListening(); return; }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_AUDIO); return;
        }
        saveCurrentDialog();
        estonian.clear(); russian.clear(); pending.clear(); page = 0; currentSaved = false; currentStarted = new SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(new Date());
        updatePage(); startButton.setText("■ ОСТАНОВИТЬ");
        startListening();
    }

    private void startListening() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) { status.setText("Распознавание речи недоступно на этом телефоне."); return; }
        if (recognizer != null) { recognizer.destroy(); }
        recognizer = SpeechRecognizer.createSpeechRecognizer(this);
        recognizer.setRecognitionListener(new RecognitionListener() {
            public void onReadyForSpeech(Bundle p) { listening=true; status.setText("Слушаю эстонскую речь…"); }
            public void onBeginningOfSpeech() {}
            public void onRmsChanged(float r) {}
            public void onBufferReceived(byte[] b) {}
            public void onEndOfSpeech() { listening=false; }
            public void onError(int e) { listening=false; if (startButton != null) startButton.setText("▶ НАЧАТЬ"); status.setText("Распознавание остановилось. Нажми «НАЧАТЬ» для нового диалога."); }
            public void onResults(Bundle b) { handleResults(b, false); restartListening(); }
            public void onPartialResults(Bundle b) { handleResults(b, true); }
            public void onEvent(int t, Bundle p) {}
        });
        launchRecognizer();
    }
    private void launchRecognizer() {
        if (recognizer == null) return;
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "et-EE");
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "et-EE");
        i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
        try { recognizer.startListening(i); } catch (Exception e) { status.setText("Не удалось запустить распознавание речи."); }
    }
    private void restartListening() {
        if (!listening && recognizer != null) {
            recognizer.startListening(new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
              .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
              .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "et-EE")
              .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true).putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1));
        }
    }
    private void handleResults(Bundle b, boolean partial) {
        ArrayList<String> matches = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        if (matches == null || matches.isEmpty()) return;
        String phrase = matches.get(0).trim(); if (phrase.isEmpty()) return;
        if (partial) { status.setText("Распознано: " + phrase); return; }
        if (estonian.isEmpty() || !estonian.get(estonian.size()-1).equals(phrase)) {
            estonian.add(phrase); russian.add("Перевод…"); translatePhrase(phrase, russian.size()-1); page = Math.max(0,(estonian.size()-1)/PAGE_SIZE); updatePage();
        }
    }
    private void translatePhrase(String phrase, int index) {
        if (!translatorReady) { pending.add(phrase); return; }
        translator.translate(phrase).addOnSuccessListener(t -> {
            if (index < russian.size()) { russian.set(index,t); updatePage(); }
        }).addOnFailureListener(e -> { if(index < russian.size()) russian.set(index,"Перевод не получен"); updatePage(); });
    }
    private void translatePending() {
        for (String p : new ArrayList<>(pending)) { int idx=estonian.indexOf(p); if(idx>=0) translatePhrase(p,idx); }
        pending.clear();
    }
    private void stopListening() {
        listening=false; if(recognizer!=null) recognizer.stopListening();
        startButton.setText("▶ НАЧАТЬ"); status.setText("Диалог остановлен. Он сохранится автоматически.");
        saveCurrentDialog();
    }
    private void changePage(int d) {
        int max = Math.max(0,(estonian.size()-1)/PAGE_SIZE);
        page = Math.max(0,Math.min(max,page+d)); updatePage();
    }
    private void updatePage() {
        StringBuilder e=new StringBuilder(), r=new StringBuilder();
        int from=page*PAGE_SIZE, to=Math.min(estonian.size(),from+PAGE_SIZE);
        for(int i=from;i<to;i++){ e.append(estonian.get(i)).append("\n\n"); r.append(i<russian.size()?russian.get(i):"Перевод…").append("\n\n"); }
        etText.setText(e.toString()); ruText.setText(r.toString());
    }
    private void saveCurrentDialog() {
        if(estonian.isEmpty() || currentSaved) return;
        try {
            JSONObject obj=new JSONObject(); obj.put("date",currentStarted.isEmpty()?new SimpleDateFormat("dd.MM.yyyy HH:mm",Locale.getDefault()).format(new Date()):currentStarted);
            JSONArray es=new JSONArray(), rs=new JSONArray(); for(String s:estonian)es.put(s); for(String s:russian)rs.put(s);
            obj.put("et",es); obj.put("ru",rs);
            JSONArray next=new JSONArray(); next.put(obj);
            for(int i=0;i<history.length();i++) next.put(history.getJSONObject(i));
            history=next; prefs.edit().putString("dialogs",history.toString()).apply(); currentSaved = true;
        } catch(Exception ignored) {}
    }
    private void loadHistory() { try { history=new JSONArray(prefs.getString("dialogs","[]")); } catch(Exception e){history=new JSONArray();} }
    private void showHistory() {
        if(history.length()==0){ new AlertDialog.Builder(this).setMessage("Сохранённых диалогов пока нет.").setPositiveButton("OK",null).show(); return; }
        String[] items=new String[history.length()];
        for(int i=0;i<history.length();i++){ JSONObject o=history.optJSONObject(i); items[i]=(o==null?"":o.optString("date"))+"  ·  "+(o==null?0:o.optJSONArray("et").length())+" фраз"; }
        new AlertDialog.Builder(this).setTitle("История диалогов").setItems(items,(d,which)->showDialogActions(which)).setNegativeButton("Закрыть",null).show();
    }
    private void showDialogActions(int index) {
        String[] actions={"Открыть","Удалить","Назад"};
        new AlertDialog.Builder(this).setTitle(itemsTitle(index)).setItems(actions,(d,which)->{
            if(which==0) openSavedDialog(index);
            else if(which==1) new AlertDialog.Builder(this).setMessage("Удалить этот диалог?").setNegativeButton("Отмена",null).setPositiveButton("Удалить",(a,b)->deleteDialog(index)).show();
        }).show();
    }
    private String itemsTitle(int i){return history.optJSONObject(i)==null?"Диалог":history.optJSONObject(i).optString("date");}
    private void openSavedDialog(int index) {
        stopIfNeeded(); JSONObject o=history.optJSONObject(index); if(o==null)return;
        estonian.clear(); russian.clear(); JSONArray es=o.optJSONArray("et"),rs=o.optJSONArray("ru");
        if(es!=null)for(int i=0;i<es.length();i++)estonian.add(es.optString(i));
        if(rs!=null)for(int i=0;i<rs.length();i++)russian.add(rs.optString(i));
        currentStarted=o.optString("date"); page=0; updatePage(); status.setText("Просмотр сохранённого диалога");
    }
    private void stopIfNeeded(){if(listening)stopListening();}
    private void deleteDialog(int index) {
        JSONArray n=new JSONArray(); for(int i=0;i<history.length();i++)if(i!=index)n.put(history.optJSONObject(i));
        history=n; prefs.edit().putString("dialogs",history.toString()).apply(); showHistory();
    }
    @Override public void onRequestPermissionsResult(int r,String[] p,int[] g) {
        super.onRequestPermissionsResult(r,p,g);
        if(r==REQ_AUDIO && g.length>0 && g[0]==PackageManager.PERMISSION_GRANTED) startNewDialog();
        else status.setText("Разреши доступ к микрофону, чтобы распознавать речь.");
    }
    @Override protected void onDestroy(){ if(recognizer!=null)recognizer.destroy(); if(translator!=null)translator.close(); super.onDestroy(); }
}
