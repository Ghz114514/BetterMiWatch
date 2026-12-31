package com.ghzzz.bmw.m;

import android.content.ComponentName;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.regex.Pattern;

/** Bounded transparent format; no machine/user input becomes a command. Certificate hashes pin selection identity. */
public final class ProjectionSelections {
    private ProjectionSelections(){}
        // A single CursorWindow/IPC value stays comfortably below Android's ~1 MiB transaction budget.
    // This is a serialized-size safeguard, not a limit on the number of eligible installed apps.
    public static final int MAX_CHARS=262144;
    private static final Pattern CERT=Pattern.compile("[0-9A-F]{64}");
    public record Entry(ComponentName component,String signer){}
    public static String encode(List<Entry> input){
        if(input==null)return null;
        ArrayList<String> lines=new ArrayList<>();HashSet<String> pkgs=new HashSet<>();int length=0;
        for(Entry e:input){
            if(e==null||e.component()==null||e.signer()==null||!CERT.matcher(e.signer()).matches()||
                                !ProjectionConfig.packageAllowed(e.component().getPackageName())||!pkgs.add(e.component().getPackageName())||
                !OwnProjectionRoutes.storedIdentityAllowed(e.component(),e.signer()))return null;
            String c=e.component().flattenToString();
            if(c.length()>512||c.indexOf('|')>=0||c.indexOf('\n')>=0||c.indexOf('\r')>=0||
                !e.component().equals(ComponentName.unflattenFromString(c)))return null;
            length+=c.length()+65+(lines.isEmpty()?0:1);if(length>MAX_CHARS)return null;lines.add(c+"|"+e.signer());
        }
        lines.sort(String::compareTo);
        return String.join("\n",lines);
    }
    public static List<Entry> decode(String encoded){
        if(encoded==null||encoded.length()>MAX_CHARS)return null;
        if(encoded.isEmpty())return List.of();
        String[] lines=encoded.split("\n",-1);

        ArrayList<Entry> entries=new ArrayList<>();
        for(String line:lines){
            int sep=line.indexOf('|');
            if(sep<=0||sep!=line.lastIndexOf('|'))return null;
            String value=line.substring(0,sep);
            ComponentName c=ComponentName.unflattenFromString(value);
            if(c==null||!c.flattenToString().equals(value))return null;
            entries.add(new Entry(c,line.substring(sep+1)));
        }
        String canonical=encode(entries);
        return canonical!=null&&canonical.equals(encoded)?List.copyOf(entries):null;
    }
}