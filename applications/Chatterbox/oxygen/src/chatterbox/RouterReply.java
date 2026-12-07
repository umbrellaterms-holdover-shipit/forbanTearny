package chatterbox;

import java.io.IOException;
import java.util.*;
import static chatterbox.Json.*;

/** A successful HTTP response is not necessarily a complete, valid model answer. */
final class RouterReply {
    static final class Invalid extends IOException {
        final String code;
        final boolean retryable;
        Invalid(String code, String message, boolean retryable) {
            super(message); this.code=code; this.retryable=retryable;
        }
    }
    static String formatCount(long value){return String.format(Locale.US,"%,d",value);}
    static int parseBudget(String text) {
        String value=text.strip();
        try{if(value.matches("[0-9]+|[0-9]{1,3}(,[0-9]{3})+")){int count=Integer.parseInt(value.replace(",",""));if(count>0)return count;}}
        catch(NumberFormatException ignored){}
        throw new IllegalArgumentException("Token and character limits must be positive whole numbers (for example, 4,096).");
    }
    static Long reportedCount(Object value){return value instanceof Number n&&n.longValue()>=0?n.longValue():null;}
    static String tokenLimitMessage(Map<String,Object> response,int limit){
        var usage=response.get("usage") instanceof Map<?,?>?map(response.get("usage")):obj();
        var details=usage.get("completion_tokens_details") instanceof Map<?,?>?map(usage.get("completion_tokens_details")):obj();
        Long total=reportedCount(usage.get("completion_tokens")), reasoning=reportedCount(details.get("reasoning_tokens"));
        Long answer=total!=null&&reasoning!=null&&total>=reasoning?total-reasoning:null;
        String headline=total!=null&&total<limit?"The provider stopped generation at its output limit. Your configured output-token budget was ":"The model ran out of the output-token budget you set: ";
        return headline+formatCount(limit)+" tokens per request. Reasoning tokens used: "+(reasoning==null?"not reported":formatCount(reasoning))+". Response tokens used: "+(answer==null?"not reported":formatCount(answer))+". Increase the limit in Settings > Generation budget, or disable model reasoning where supported.";
    }
    static int budget(Map<String,Object> config,int attempt){int base=parseBudget(Objects.toString(config.getOrDefault("max_output_tokens",AppDefaults.OUTPUT)));return attempt==1?base:parseBudget(Objects.toString(config.getOrDefault("retry_output_tokens",base)));}
    static boolean retryEnabled(Map<String,Object> config){return Boolean.TRUE.equals(config.get("retry_invalid_reply"));}
    static Map<String,Object> choice(Map<String,Object> response) {
        if(response.get("choices") instanceof List<?> choices && !choices.isEmpty() && choices.get(0) instanceof Map<?,?>) return map(choices.get(0));
        return obj();
    }
    static String content(Map<String,Object> choice) {
        return choice.get("message") instanceof Map<?,?>?s(map(choice.get("message")),"content"):"";
    }
    static String finish(Map<String,Object> choice) {
        String value=s(choice,"finish_reason");
        return Set.of("stop","length","content_filter","tool_calls","error","function_call","").contains(value)?value:"other";
    }
    static int reasoningTokens(Map<String,Object> response) {
        if(response.get("usage") instanceof Map<?,?>){var u=map(response.get("usage"));if(u.get("completion_tokens_details") instanceof Map<?,?>)return n(map(u.get("completion_tokens_details")),"reasoning_tokens",0);}
        return 0;
    }
    static Map<String,Object> decode(String phase,Map<String,Object> response)throws Invalid {
        var choice=choice(response);String finish=finish(choice),text=content(choice).strip();
        if(response.get("error")!=null || choice.get("error")!=null)throw new Invalid("provider_error","OpenRouter reported a generation error (HTTP success did not mean generation success).",false);
        if(finish.equals("length"))throw new Invalid("token_limit","Model hit its output-token limit before completing the JSON response.",true);
        if(!finish.isBlank()&&!finish.equals("stop"))throw new Invalid("finish_"+finish,"Model stopped unexpectedly: "+finish+".",false);
        if(text.isBlank())throw new Invalid("empty_content","Model returned no visible answer.",true);
        if(text.startsWith("```"))text=text.replaceFirst("(?i)^```(?:json)?\\s*","").replaceFirst("\\s*```$","");
        Map<String,Object> data;
        try{data=map(parse(text));}catch(RuntimeException ex){throw new Invalid("invalid_json","Model returned malformed or incomplete JSON.",true);}
        switch(phase){
            case "wander" -> {String action=s(data,"action");if(!Set.of("walk","search","finish").contains(action)||(!action.equals("finish")&&s(data,"target").isBlank()))throw new Invalid("invalid_action","Model returned no valid navigation action or target.",true);}
            case "discovery" -> {if(s(data,"title").isBlank()||s(data,"note").isBlank()||s(data,"question").isBlank())throw new Invalid("invalid_discovery","Model omitted a discovery title, note or question.",true);}
            case "shorten" -> {if(s(data,"question").isBlank())throw new Invalid("invalid_shortening","Model omitted the shortened question.",false);}
            case "remodel" -> {if(!Set.of("none","carry","weave","cut","nest","extract").contains(s(data,"action")))throw new Invalid("invalid_remodel","Ant returned no valid remodeling action.",false);}
            case "novelty" -> {if(!(data.get("novel") instanceof Boolean))throw new Invalid("invalid_novelty","Model did not return a boolean novelty decision.",true);}
            default -> throw new Invalid("invalid_phase","Unknown model request phase.",false);
        }
        return data;
    }
}
