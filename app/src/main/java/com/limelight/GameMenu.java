package com.limelight;

import java.util.ArrayList;
import java.util.List;

final class GameMenu {
    enum Action { PLAY, WAIT, REPAIR, WINDOW, TERMS, DIRECT, STATS, RETURN, DISCONNECT, END }
    final List<Action> actions=new ArrayList<>();
    private final List<String> rows=new ArrayList<>();

    GameMenu(boolean waiting,boolean connected,boolean delayed,boolean windows,boolean stats,boolean terms) {
        this(waiting,connected,delayed,windows,stats,terms,false);
    }

    GameMenu(boolean waiting,boolean connected,boolean delayed,boolean windows,boolean stats,boolean terms,
             boolean repair) {
        if(waiting) {
            add(Action.WAIT,"Weiter warten");
            if(connected && delayed && repair)add(Action.REPAIR,"Stream wiederherstellen");
            if(connected && windows)add(Action.WINDOW,"Spielfenster wählen");
            if(connected && terms)add(Action.TERMS,"Steam-Bedingungen prüfen");
            if(connected && delayed)add(Action.DIRECT,"Stream ansehen (Desktop möglich)");
            add(Action.RETURN,"Zur Bibliothek");
        } else if(connected) {
            add(Action.PLAY,"Weiterspielen");
            if(windows)add(Action.WINDOW,"Spielfenster wählen");
            add(Action.STATS,stats?"Statistik ausblenden":"Statistik einblenden");
            if(repair)add(Action.REPAIR,"Stream wiederherstellen");
            add(Action.DISCONNECT,"Stream trennen");
            add(Action.END,"Spiel beenden");
        } else add(Action.RETURN,"Zur Bibliothek");
    }

    android.app.Dialog show(android.app.Activity activity,String game,ConsoleDock.Pick select){
        boolean waiting=actions.contains(Action.WAIT);
        android.widget.TextView detail=new android.widget.TextView(activity);
        detail.setSingleLine(true);
        detail.setEllipsize(android.text.TextUtils.TruncateAt.END);
        detail.setText(game+(waiting?"":"  ·  Verbunden"));
        return ConsoleDock.panel(activity,waiting?"Spielstart":"Spielmenü",detail,labels(),select,-1,
                actions.indexOf(Action.END),actions.indexOf(Action.WINDOW));
    }

    private void add(Action action,String label){ actions.add(action);rows.add(label); }
    String[] labels(){ return rows.toArray(new String[0]); }
}
