package chatterbox;

import java.util.*;
import static chatterbox.Json.*;

/** Immutable per-field catalog restriction. Disabled questions are never eligible. */
record FieldFilter(String scope,String query,String folder,Set<String> ids) {
    static final String ALL="All enabled questions",LINKED="Linked discoveries",IMPORTED="Standalone questions";
    static final FieldFilter DEFAULT=new FieldFilter(ALL,"","",Set.of());
    FieldFilter{
        if(!Set.of(ALL,LINKED,IMPORTED).contains(scope))scope=ALL;
        query=Objects.requireNonNullElse(query,"").strip();
        folder=Objects.requireNonNullElse(folder,"").strip().replace('\\','/').replaceAll("^/+|/+$","");
        ids=Set.copyOf(ids);
    }
    boolean matches(Map<String,Object> row){
        if(Boolean.FALSE.equals(row.get("enabled")))return false;
        String path=s(row,"note"),id=s(row,"id");
        if(scope.equals(LINKED)&&path.isBlank()||scope.equals(IMPORTED)&&!path.isBlank())return false;
        if(!ids.isEmpty()&&!ids.contains(id))return false;
        String normalized=path.replace('\\','/').toLowerCase(Locale.ROOT);
        if(!folder.isBlank()&&!normalized.startsWith(folder.toLowerCase(Locale.ROOT)+"/"))return false;
        String haystack=(s(row,"question")+" "+path).toLowerCase(Locale.ROOT);
        for(String term:query.toLowerCase(Locale.ROOT).split("\\s+"))if(!haystack.contains(term))return false;
        return true;
    }
    Map<String,Object> json(){return obj("scope",scope,"query",query,"folder",folder,"ids",new TreeSet<>(ids));}
    static FieldFilter read(Object raw){
        if(!(raw instanceof Map<?,?>))return DEFAULT;
        var data=map(raw);var ids=new HashSet<String>();
        if(data.get("ids") instanceof List<?> values)for(Object value:values)if(value instanceof String id&&!id.isBlank())ids.add(id);
        return new FieldFilter(s(data,"scope",ALL),s(data,"query"),s(data,"folder"),ids);
    }
}
