package chatterbox;

/** Pure resource and gain policy used by the shared native mixer. */
final class FieldMix {
    static int target(int index,int fields,int budget,int perField){
        if(fields<=0||index<0||index>=fields||budget<=0)return 0;
        return Math.min(perField,budget/fields+(index<budget%fields?1:0));
    }
    static int allowance(int target,int owned,int available){
        return Math.min(target,owned+Math.max(0,available));
    }
    static float scale(double estimatedPeak){
        return (float)Math.min(1,.95/Math.max(.95,estimatedPeak));
    }
}
