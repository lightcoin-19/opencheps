package com.opencheps.ui;

import android.os.Bundle;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.Gravity;
import android.widget.*;
import androidx.appcompat.app.AppCompatActivity;
import com.opencheps.engine.StockfishEngine;
import com.opencheps.util.Prefs;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Local analysis of completed games, using a UCI move list. No screen access. */
public class TrainingActivity extends AppCompatActivity {
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private StockfishEngine engine;
    private SharedPreferences prefs;
    private boolean german;
    private EditText moves;
    private SeekBar ply, strength;
    private TextView result, position;
    private Button analyze;
    private LinearLayout root;
    private int dp(float n) { return Math.round(n * getResources().getDisplayMetrics().density); }
    private String tr(String de, String en) { return german ? de : en; }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = Prefs.get(this);
        german = prefs.getBoolean("training_german", Locale.getDefault().getLanguage().equals("de"));
        render();
    }

    private TextView text(String value, int size, int color) {
        TextView t = new TextView(this);
        t.setText(value); t.setTextSize(size); t.setTextColor(color);
        return t;
    }
    private void heading(String value) {
        TextView t = text(value, 16, 0xFFE6EAF0);
        t.setTypeface(null, Typeface.BOLD);
        t.setPadding(0, dp(18), 0, dp(8));
        root.addView(t);
    }
    private Button button(String value, Runnable action) {
        Button b = new Button(this); b.setText(value);
        b.setAllCaps(false); b.setOnClickListener(v -> action.run());
        root.addView(b); return b;
    }
    private void render() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true); scroll.setBackgroundColor(0xFF101218);
        root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20),dp(20),dp(20),dp(30)); scroll.addView(root);
        setContentView(scroll);
        TextView title = text("OpenCheps", 28, Color.WHITE);
        title.setTypeface(null, Typeface.BOLD); root.addView(title);
        root.addView(text(tr("TRAINING  •  LOKAL  •  STOCKFISH 18","TRAINING  •  LOCAL  •  STOCKFISH 18"),12,0xFF94A3B8));
        button(german ? "English" : "Deutsch", () -> {
            save(); german = !german; prefs.edit().putBoolean("training_german",german).apply(); render();
        });
        heading(tr("Abgeschlossene Partie analysieren","Review completed game"));
        root.addView(text(tr("PGN oder Zugliste einfügen (1. e4 e5 2. Nf3 oder e2e4 e7e5 g1f3). Nur bereits beendete Partien oder eigene Übungspositionen.",
            "Paste PGN or a coordinate move list (1. e4 e5 2. Nf3 or e2e4 e7e5 g1f3). Use completed games or private practice positions only."),14,0xFFBAC2D0));
        moves = new EditText(this);
        moves.setTextColor(Color.WHITE); moves.setHintTextColor(0xFF94A3B8);
        moves.setHint("1. e4 e5 2. Nf3 Nc6"); moves.setText(prefs.getString("training_moves",""));
        moves.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        moves.setMinLines(3); root.addView(moves);
        position = text("",14,0xFFBAC2D0); root.addView(position);
        ply = new SeekBar(this); root.addView(ply);
        strength = new SeekBar(this); strength.setMax(2); strength.setProgress(prefs.getInt("training_strength",1));
        TextView strengthLabel = text("",14,0xFFBAC2D0);
        root.addView(strengthLabel); root.addView(strength);
        Runnable strengthText = () -> strengthLabel.setText(tr("Analysetiefe: ","Analysis effort: ") +
            new String[]{tr("Schnell","Fast"),tr("Normal","Balanced"),tr("Tief","Deep")}[strength.getProgress()]);
        strengthText.run(); strength.setOnSeekBarChangeListener(listener(v -> {prefs.edit().putInt("training_strength",v).apply(); strengthText.run();}));
        Runnable update = () -> position.setText(tr("Position nach Halbzug ","Position after ply ") + ply.getProgress() + " / " + ply.getMax());
        ply.setOnSeekBarChangeListener(listener(v -> update.run()));
        moves.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s,int start,int count,int after) {}
            public void onTextChanged(CharSequence s,int start,int before,int count) {syncPly();}
            public void afterTextChanged(android.text.Editable e) {}
        });
        syncPly();
        ply.setProgress(Math.min(ply.getMax(), prefs.getInt("training_ply", ply.getMax())));
        analyze = button(tr("Position analysieren","Analyze position"),this::analyze);
        button(tr("Übungsposition speichern","Save practice position"), () -> {
            save(); Toast.makeText(this,tr("Lokal gespeichert","Saved locally"),Toast.LENGTH_SHORT).show();
        });
        result = text("",15,0xFFE6EAF0); result.setTextIsSelectable(true);
        result.setPadding(dp(10),dp(12),dp(10),dp(12)); result.setBackgroundColor(0xFF202530);
        root.addView(result);
        heading(tr("Overlay-Einstellungen","Overlay settings"));
        root.addView(text(tr("Nur für erlaubtes Bot-Training. Keine Analyse gegen echte Spieler.",
            "For permitted bot practice only. No assistance against human players."),12,0xFFBAC2D0));
        addSetting(tr("Rahmengröße (dp)","Board size adjustment (dp)"),"board_size_dp",-100,100,0);
        addSetting(tr("Pfeiltransparenz (%)","Arrow opacity (%)"),"arrow_opacity",15,100,85);
        addSetting(tr("Rechenkerne","Engine threads"),"engine_threads",1,4,2);
        addSetting(tr("Engine-Speicher (MB)","Engine hash (MB)"),"engine_hash",16,128,48);
        addSetting(tr("Aufnahmeintervall (ms)","Capture interval (ms)"),"sample_ms",250,1200,500);
        Spinner colors = new Spinner(this);
        String[] palettes = {tr("Standard","Standard"),tr("Kontrast","High contrast"),tr("Monochrom","Monochrome")};
        colors.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_spinner_dropdown_item,palettes));
        colors.setSelection(prefs.getInt("arrow_palette",0));
        colors.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
            public void onItemSelected(android.widget.AdapterView<?> a,android.view.View v,int pos,long id){prefs.edit().putInt("arrow_palette",pos).apply();}
            public void onNothingSelected(android.widget.AdapterView<?> a){}
        });
        root.addView(colors);
        button(tr("Einstellungen zurücksetzen","Reset settings"),() -> {
            save(); prefs.edit().remove("board_size_dp").remove("board_lock").remove("board_full_width").remove("arrow_opacity").remove("engine_threads").remove("engine_hash").remove("sample_ms").remove("arrow_palette").remove("overlay_offset_x_dp").remove("overlay_offset_y_dp").apply(); render();
        });
    }
    private interface Change { void apply(int value); }
    private SeekBar.OnSeekBarChangeListener listener(Change f) {
        return new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar s,int n,boolean user){f.apply(n);}
            public void onStartTrackingTouch(SeekBar s){}
            public void onStopTrackingTouch(SeekBar s){}
        };
    }
    private void addSetting(String name,String key,int min,int max,int def) {
        TextView t=text("",14,0xFFBAC2D0); root.addView(t);
        SeekBar bar=new SeekBar(this); bar.setMax(max-min);
        int n=prefs.getInt(key,def); bar.setProgress(n-min); t.setText(name+": "+n); root.addView(bar);
        bar.setOnSeekBarChangeListener(listener(v -> {t.setText(name+": "+(v+min));prefs.edit().putInt(key,v+min).apply();}));
    }
    private void syncPly() {
        int n;
        try { n=parse(moves.getText().toString()).size(); }
        catch(Exception e) { n=0; }
        ply.setMax(Math.min(n,400)); ply.setProgress(ply.getMax());
        position.setText(tr("Position nach Halbzug ","Position after ply ")+ply.getProgress()+" / "+ply.getMax());
    }
    private void save() {
        if(moves!=null && ply!=null) prefs.edit().putString("training_moves",moves.getText().toString()).putInt("training_ply",ply.getProgress()).apply();
    }
    private List<String> parse(String s) {
        List<String> out=new ArrayList<>();
        if(s.trim().isEmpty()) return out;
        if(s.length()>40000)throw new IllegalArgumentException(tr("Eingabe zu lang","Input too long"));
        if(java.util.regex.Pattern.compile("(?im)^\\s*\\[\\s*(FEN|SetUp)\\s+").matcher(s).find())
            throw new IllegalArgumentException(tr("Nur normale Startposition unterstützt","Only standard initial position supported"));
        String clean=s.replaceAll("(?m)^\\s*\\[[^\\r\\n]*\\]\\s*"," ")
            .replaceAll("(?s)\\{[^}]*\\}"," ").replaceAll("(?m);[^\\r\\n]*"," ");
        String prior;
        do {prior=clean;clean=clean.replaceAll("\\([^()]*\\)"," ");}while(!prior.equals(clean));
        clean=clean.replaceAll("\\$\\d+"," ").replaceAll("\\d+\\.(?:\\.\\.)?"," ").trim();
        if(clean.isEmpty())return out;
        for(String m:clean.split("\\s+")) {
            if(m.matches("1-0|0-1|1/2-1/2|\\*"))break;
            if(m.equals("e.p."))continue;
            if(!m.matches("[a-h][1-8][a-h][1-8][qrbn]?|[KQRBN]?[a-h]?[1-8]?x?[a-h][1-8](?:=?[QRBN])?[+#?!]*|[O0]-[O0](?:-[O0])?[+#?!]*"))
                throw new IllegalArgumentException(tr("Ungültige Notation: ","Invalid notation: ")+m);
            if(out.size()>=400)throw new IllegalArgumentException(tr("Maximal 400 Halbzüge","Maximum 400 plies"));
            out.add(m);
        }
        return out;
    }
    private void analyze() {
        final List<String> all;
        try{all=parse(moves.getText().toString());}catch(Exception e){result.setText(e.getMessage());return;}
        final int count=Math.min(ply.getProgress(),all.size());
        final int ms=new int[]{300,800,1800}[strength.getProgress()];
        final List<String> prefix=new ArrayList<>(all.subList(0,count));
        save(); analyze.setEnabled(false); result.setText(tr("Stockfish analysiert …","Stockfish analyzing …"));
        worker.execute(() -> {
            String output;
            try {
                if(engine==null){engine=new StockfishEngine();engine.start(getApplicationContext());}
                String fen=engine.replay(prefix);
                List<StockfishEngine.Pv> options=engine.topMoves(fen,ms,3);
                StringBuilder b=new StringBuilder(tr("Position: ","Position: ")).append(fen).append("\n\n");
                if(options.isEmpty()) b.append(tr("Keine legalen Züge.","No legal moves."));
                for(int i=0;i<options.size();i++){
                    StockfishEngine.Pv p=options.get(i);
                    b.append(i+1).append(". ").append(p.uci).append("   ").append(score(p)).append("\n");
                }
                if(!options.isEmpty()) {
                    StockfishEngine.Pv p=options.get(0);
                    b.append("\n").append(tr("Warum ansehen: ","What to examine: ")).append(p.uci.substring(0,2)).append(" → ").append(p.uci.substring(2,4));
                    b.append(p.mate?tr(" · Mattsequenz erkannt"," · Forced mate found"):tr(" · höchste berechnete Bewertung"," · highest searched evaluation"));
                    b.append("\\n").append(explain(fen,p.uci));
                    if(options.size()>1 && !p.mate && !options.get(1).mate)
                        b.append("\n").append(tr("Vorsprung vor Alternative: ","Lead over alternative: ")).append(String.format(Locale.US,"%.2f",(p.cp-options.get(1).cp)/100.0));
                }
                if(count>0&&!options.isEmpty()&&!options.get(0).mate){
                    String before=engine.replay(prefix.subList(0,count-1));
                    List<StockfishEngine.Pv> prior=engine.topMoves(before,ms,1);
                    if(!prior.isEmpty()&&!prior.get(0).mate){
                        double loss=(prior.get(0).cp+options.get(0).cp)/100.0;
                        b.append("\n\n").append(tr("Letzter Zug: ","Last move: ")).append(prefix.get(count-1));
                        b.append("\n").append(tr("Geschätzter Bewertungsverlust: ","Estimated evaluation loss: ")).append(String.format(Locale.US,"%.2f",Math.max(0,loss)));
                        if(loss>=1.5)b.append(tr(" · möglicher taktischer Fehler"," · possible tactical error"));
                    }
                }
                output=b.toString();
            }catch(Exception e){output=tr("Analyse fehlgeschlagen: ","Analysis failed: ")+e.getMessage();}
            final String value=output;
            runOnUiThread(() -> {if(!isFinishing()&&!isDestroyed()){result.setText(value);analyze.setEnabled(true);}});
        });
    }
    private char pieceAt(String fen, String square) {
        String[] rows=fen.split(" ")[0].split("/");
        int target=square.charAt(0)-'a', f=0;
        for(char p:rows[8-(square.charAt(1)-'0')].toCharArray()){
            if(p>='1'&&p<='8'){if(target>=f&&target<f+p-'0')return '.';f+=p-'0';}
            else {if(f==target)return p;f++;}
        }
        return '.';
    }
    private String explain(String fen, String move) {
        if(move.length()<4)return "";
        String from=move.substring(0,2),to=move.substring(2,4);
        char p=Character.toLowerCase(pieceAt(fen,from));
        String name;
        switch(p){
            case 'p':name=tr("Bauer","Pawn");break;
            case 'n':name=tr("Springer","Knight");break;
            case 'b':name=tr("Läufer","Bishop");break;
            case 'r':name=tr("Turm","Rook");break;
            case 'q':name=tr("Dame","Queen");break;
            case 'k':name=tr("König","King");break;
            default:name=tr("Figur","Piece");
        }
        if(p=='k'&&Math.abs(from.charAt(0)-to.charAt(0))==2)return tr("Rochade: König und Turm bewegen sich gemeinsam.","Castling: the king and rook move together.");
        boolean capture=pieceAt(fen,to)!='.'||(p=='p'&&from.charAt(0)!=to.charAt(0));
        return name+" "+from+(capture?" × ":" → ")+to+
                (move.length()==5?tr(" · Umwandlung"," · Promotion"):"")+
                (capture?tr(" · schlägt eine Figur"," · captures a piece"):"");
    }
    private String score(StockfishEngine.Pv p) {
        if(p.mate)return (p.cp<0?"-":"+")+"M"+(100000-Math.abs(p.cp));
        return String.format(Locale.US,"%+.2f",p.cp/100.0);
    }
    @Override protected void onPause(){super.onPause();save();}
    @Override protected void onDestroy(){worker.execute(() -> {if(engine!=null)engine.stop();});worker.shutdown();super.onDestroy();}
}
