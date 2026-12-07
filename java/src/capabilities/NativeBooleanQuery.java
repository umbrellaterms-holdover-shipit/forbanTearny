package capabilities;

import java.text.Normalizer;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Boolean query parser and evaluator for Playground Build 14.
 * Independent of the BM25 index. Supports AND, OR, NOT, parentheses, quoted phrases.
 * Precedence: NOT > AND > OR. Adjacent terms are implicitly AND.
 */
public final class NativeBooleanQuery {
    private static final Pattern TOKEN = Pattern.compile("[\\p{L}\\p{N}\\p{M}]+");
    private static final int MAX_INPUT = 1000;
    private static final int MAX_DEPTH = 20;
    private static final int MAX_TERMS = 50;

    // ---- Public API ----

    public static BooleanExpr parse(String input) {
        if (input == null) throw new IllegalArgumentException("Input must not be null");
        if (input.length() > MAX_INPUT) throw new IllegalArgumentException("Query exceeds " + MAX_INPUT + " characters");
        Parser parser = new Parser(input);
        BooleanExpr expr = parser.parseOr();
        if (parser.pos < parser.tokens.size()) {
            throw new IllegalArgumentException("Unexpected tokens after expression at position " + parser.tokens.get(parser.pos).pos);
        }
        return expr;
    }

    public static QueryResult evaluate(BooleanExpr expr, String passage) {
        if (passage == null) passage = "";
        List<String> passageTokens = tokenize(passage);
        Set<String> matchedTerms = new HashSet<>();
        boolean match = eval(expr, passageTokens, matchedTerms);
        return new QueryResult(match, expr.toString(), Collections.unmodifiableSet(matchedTerms));
    }

    // ---- Expression types ----

    public sealed interface BooleanExpr permits TermExpr, NotExpr, AndExpr, OrExpr, PhraseExpr {}

    public record TermExpr(String term) implements BooleanExpr {
        @Override
        public String toString() {
            return escape(term);
        }
    }

    public record NotExpr(BooleanExpr child) implements BooleanExpr {
        @Override
        public String toString() {
            return "NOT " + (child instanceof OrExpr ? "(" + child + ")" : child.toString());
        }
    }

    public record AndExpr(List<BooleanExpr> children) implements BooleanExpr {
        @Override
        public String toString() {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < children.size(); i++) {
                if (i > 0) sb.append(" AND ");
                BooleanExpr c = children.get(i);
                if (c instanceof OrExpr) sb.append("(").append(c).append(")");
                else sb.append(c);
            }
            return sb.toString();
        }
    }

    public record OrExpr(List<BooleanExpr> children) implements BooleanExpr {
        @Override
        public String toString() {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < children.size(); i++) {
                if (i > 0) sb.append(" OR ");
                sb.append(children.get(i));
            }
            return sb.toString();
        }
    }

    public record PhraseExpr(List<String> tokens) implements BooleanExpr {
        @Override
        public String toString() {
            return "\"" + String.join(" ", tokens) + "\"";
        }
    }

    public record QueryResult(boolean matched, String expression, Set<String> matchedTerms) {}

    // ---- Tokenization ----

    private static List<String> tokenize(String s) {
        String normalized = Normalizer.normalize(s.toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "");
        List<String> out = new ArrayList<>();
        Matcher m = TOKEN.matcher(normalized);
        while (m.find()) {
            String token = m.group();
            if (token.length() <= 128) out.add(token);
        }
        return out;
    }

    private static String escape(String s) {
        if (s.isEmpty() || s.contains(" ") || s.contains("\"") || s.contains("(") || s.contains(")") ||
                s.equalsIgnoreCase("AND") || s.equalsIgnoreCase("OR") || s.equalsIgnoreCase("NOT")) {
            return "\"" + s.replace("\"", "\\\"") + "\"";
        }
        return s;
    }

    // ---- Evaluation ----

    private static boolean eval(BooleanExpr expr, List<String> passageTokens, Set<String> matchedTerms) {
        if (expr instanceof TermExpr t) {
            boolean found = passageTokens.contains(normalizeTerm(t.term()));
            if (found) matchedTerms.add(normalizeTerm(t.term()));
            return found;
        } else if (expr instanceof NotExpr n) {
            return !eval(n.child(), passageTokens, matchedTerms);
        } else if (expr instanceof AndExpr a) {
            for (BooleanExpr child : a.children()) {
                if (!eval(child, passageTokens, matchedTerms)) return false;
            }
            return true;
        } else if (expr instanceof OrExpr o) {
            boolean any = false;
            for (BooleanExpr child : o.children()) {
                if (eval(child, passageTokens, matchedTerms)) any = true;
            }
            return any;
        } else if (expr instanceof PhraseExpr p) {
            List<String> phraseTokens = p.tokens().stream().map(NativeBooleanQuery::normalizeTerm).toList();
            int idx = Collections.indexOfSubList(passageTokens, phraseTokens);
            boolean found = idx >= 0;
            if (found) matchedTerms.addAll(phraseTokens);
            return found;
        }
        throw new IllegalArgumentException("Unknown expression type: " + expr);
    }

    private static String normalizeTerm(String s) {
        return Normalizer.normalize(s.toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "");
    }

    // ---- Parser ----

    private static final class Parser {
        private final List<Token> tokens;
        private int pos = 0;
        private int depth = 0;
        private int termCount = 0;

        Parser(String input) {
            this.tokens = lex(input);
        }

        private record Token(String text, int pos, boolean isPhrase, boolean isOperator, boolean isParen) {}

        private List<Token> lex(String input) {
            List<Token> result = new ArrayList<>();
            int i = 0;
            while (i < input.length()) {
                char c = input.charAt(i);
                if (Character.isWhitespace(c)) {
                    i++;
                    continue;
                }
                if (c == '(' || c == ')') {
                    result.add(new Token(String.valueOf(c), i, false, false, true));
                    i++;
                    continue;
                }
                if (c == '"') {
                    int start = i;
                    i++; // skip opening quote
                    StringBuilder phrase = new StringBuilder();
                    while (i < input.length() && input.charAt(i) != '"') {
                        if (input.charAt(i) == '\\' && i + 1 < input.length()) {
                            i++;
                            phrase.append(input.charAt(i));
                        } else {
                            phrase.append(input.charAt(i));
                        }
                        i++;
                    }
                    if (i >= input.length()) throw new IllegalArgumentException("Unterminated quote at position " + start);
                    i++; // skip closing quote
                    if (phrase.isEmpty()) throw new IllegalArgumentException("Empty phrase at position " + start);
                    result.add(new Token(phrase.toString(), start, true, false, false));
                } else {
                    int start = i;
                    while (i < input.length() && !Character.isWhitespace(input.charAt(i))
                            && input.charAt(i) != '(' && input.charAt(i) != ')' && input.charAt(i) != '"') {
                        i++;
                    }
                    String word = input.substring(start, i);
                    if (word.isEmpty()) continue;
                    String upper = word.toUpperCase(Locale.ROOT);
                    boolean isOp = upper.equals("AND") || upper.equals("OR") || upper.equals("NOT");
                    result.add(new Token(word, start, false, isOp, false));
                }
            }
            return result;
        }

        BooleanExpr parseOr() {
            depth++;
            if (depth > MAX_DEPTH) throw new IllegalArgumentException("Query exceeds maximum nesting depth");
            BooleanExpr left = parseAnd();
            while (pos < tokens.size() && tokens.get(pos).text.equalsIgnoreCase("OR")) {
                pos++;
                BooleanExpr right = parseAnd();
                left = new OrExpr(List.of(left, right));
            }
            depth--;
            return left;
        }

        BooleanExpr parseAnd() {
            depth++;
            if (depth > MAX_DEPTH) throw new IllegalArgumentException("Query exceeds maximum nesting depth");
            BooleanExpr left = parseNot();
            while (pos < tokens.size()) {
                Token tok = tokens.get(pos);
                if (tok.isParen && tok.text.equals(")")) break;
                if (tok.isOperator && tok.text.equalsIgnoreCase("OR")) break;
                if (tok.isOperator && tok.text.equalsIgnoreCase("AND")) {
                    pos++; // consume AND
                    BooleanExpr right = parseNot();
                    left = new AndExpr(List.of(left, right));
                } else {
                    // implicit AND (adjacent terms)
                    BooleanExpr right = parseNot();
                    left = new AndExpr(List.of(left, right));
                }
            }
            depth--;
            return left;
        }

        BooleanExpr parseNot() {
            depth++;
            if (depth > MAX_DEPTH) throw new IllegalArgumentException("Query exceeds maximum nesting depth");
            if (pos < tokens.size() && tokens.get(pos).text.equalsIgnoreCase("NOT")) {
                pos++;
                if (pos >= tokens.size()) throw new IllegalArgumentException("Missing operand after NOT");
                BooleanExpr child = parseNot();
                depth--;
                return new NotExpr(child);
            }
            BooleanExpr result = parsePrimary();
            depth--;
            return result;
        }

        BooleanExpr parsePrimary() {
            depth++;
            if (depth > MAX_DEPTH) throw new IllegalArgumentException("Query exceeds maximum nesting depth");
            if (pos >= tokens.size()) throw new IllegalArgumentException("Unexpected end of input");
            Token tok = tokens.get(pos);
            if (tok.isParen && tok.text.equals("(")) {
                pos++;
                BooleanExpr expr = parseOr();
                if (pos >= tokens.size() || !tokens.get(pos).isParen || !tokens.get(pos).text.equals(")")) {
                    throw new IllegalArgumentException("Missing closing parenthesis");
                }
                pos++;
                depth--;
                return expr;
            }
            if (tok.isPhrase) {
                pos++;
                String phrase = tok.text;
                List<String> phraseTokens = tokenize(phrase);
                if (phraseTokens.isEmpty()) throw new IllegalArgumentException("Empty phrase tokens");
                termCount += phraseTokens.size();
                if (termCount > MAX_TERMS) throw new IllegalArgumentException("Query exceeds maximum token count");
                if (phraseTokens.size() == 1) {
                    depth--;
                    return new TermExpr(phraseTokens.get(0));
                }
                depth--;
                return new PhraseExpr(phraseTokens);
            }
            if (tok.isOperator && (tok.text.equalsIgnoreCase("AND") || tok.text.equalsIgnoreCase("OR"))) {
                throw new IllegalArgumentException("Unexpected operator at position " + tok.pos);
            }
            pos++;
            String term = tok.text;
            termCount++;
            if (termCount > MAX_TERMS) throw new IllegalArgumentException("Query exceeds maximum token count");
            depth--;
            return new TermExpr(term);
        }
    }
}
