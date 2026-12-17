package com.demir.testhub.expression;

import com.demir.testhub.expression.Expression.Binary;
import com.demir.testhub.expression.Expression.Call;
import com.demir.testhub.expression.Expression.Literal;
import com.demir.testhub.expression.Expression.Node;
import com.demir.testhub.expression.Expression.Ref;
import com.demir.testhub.expression.Expression.Unary;
import com.demir.testhub.variable.Placeholders;
import com.demir.testhub.variable.VariableRef;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Formül metnini ağaca (Expression.Node) çevirir. İki aşama:
 *
 * 1. Sözcüklere ayırma (tokenize): "{{a}} - 0.50" → [DEĞİŞKEN a] [İŞLEM -] [DEĞER 0.50]
 * 2. Ayrıştırma (parse): sözcükleri işlem önceliğine göre ağaca dizer.
 *
 * Ayrıştırma yöntemi "recursive descent" (özyinelemeli iniş): her öncelik düzeyi için bir metot var ve her metot
 * kendinden daha öncelikli düzeyin metodunu çağırır. Öncelik aşağıdan yukarı artar:
 *
 *   or          :=  and ( "||" and )*
 *   and         :=  comparison ( "&&" comparison )*
 *   comparison  :=  additive ( ("==" | "!=" | "<" | "<=" | ">" | ">=") additive )?
 *   additive    :=  multiplicative ( ("+" | "-") multiplicative )*
 *   multiplicative := unary ( ("*" | "/" | "%") unary )*
 *   unary       :=  ("-" | "!") unary  |  primary
 *   primary     :=  sayı | metin | true | false | null | {{değişken}} | fonksiyon "(" argümanlar ")" | "(" or ")"
 *
 * "2 + 3 * 4": additive, 2'yi okur; "+" görünce sağ tarafı multiplicative'e sorar; o "3 * 4"ü bütün olarak
 * döndürür. Böylece çarpma toplamadan önce yapılır, ayrıca öncelik tablosu gerekmez.
 *
 * Tek kullanımlıktır: her formül için yeni bir nesne (Expression.parse bunu yapar).
 */
final class ExpressionParser {

    private enum Kind {
        /** sayı, metin, true, false, null */
        VALUE,
        /** {{...}} */
        REF,
        /** fonksiyon adı */
        NAME,
        /** işlem, parantez, virgül */
        OP,
        /** formülün sonu */
        END
    }

    /**
     * Bir sözcük.
     *
     * @param position formüldeki yeri (0'dan), hata mesajları için
     * @param value    yalnızca VALUE için
     * @param ref      yalnızca REF için
     */
    private record Token(Kind kind, String text, int position, Value value, VariableRef ref) {

        boolean is(String op) {
            return kind == Kind.OP && text.equals(op);
        }
    }

    private static final Set<String> TWO_CHAR_OPS = Set.of("==", "!=", "<=", ">=", "&&", "||");
    private static final String ONE_CHAR_OPS = "+-*/%<>!(),";
    private static final Set<String> COMPARISONS = Set.of("==", "!=", "<", "<=", ">", ">=");
    // Başka dillerden alışkanlıkla yazılan sözcükler → doğru işlem (hata mesajında öneri olarak).
    private static final Map<String, String> WORD_OPS = Map.of("and", "&&", "or", "||", "not", "!");

    // İç içe parantez/işaret sınırı. Her düzey Java'da birkaç metot çağrısı demek; sınırsız olsaydı
    // "((((((...))))))" gibi bir formül çağrı yığınını taşırırdı (StackOverflowError).
    private static final int MAX_DEPTH = 50;

    private final String source;
    private final List<Token> tokens;
    private int index;
    private int depth;

    ExpressionParser(String source) {
        if (source == null || source.isBlank()) {
            throw new ExpressionException("Formül boş");
        }
        if (source.length() > Expression.MAX_LENGTH) {
            throw new ExpressionException("Formül en fazla " + Expression.MAX_LENGTH + " karakter olabilir");
        }
        this.source = source;
        this.tokens = tokenize(source);
    }

    Expression parse() {
        Node root = or();
        Token next = peek();
        if (next.kind() != Kind.END) {
            String hint = next.is(",") ? "; ondalık ayırıcı olarak nokta kullanın (0.50)"
                    : "; arada bir işlem (+, -, ==, && ...) eksik olabilir";
            throw ExpressionException.at(next.position(), "beklenmeyen '" + next.text() + "'" + hint);
        }
        return new Expression(source, root);
    }

    // ---- 2. Ayrıştırma: her öncelik düzeyi bir metot ----

    private Node or() {
        Node left = and();
        while (accept("||")) {
            left = new Binary("||", left, and());
        }
        return left;
    }

    private Node and() {
        Node left = comparison();
        while (accept("&&")) {
            left = new Binary("&&", left, comparison());
        }
        return left;
    }

    private Node comparison() {
        Node left = additive();
        Token op = peek();
        if (op.kind() != Kind.OP || !COMPARISONS.contains(op.text())) {
            return left;
        }
        index++;
        Node result = new Binary(op.text(), left, additive());
        Token next = peek();
        if (next.kind() == Kind.OP && COMPARISONS.contains(next.text())) {
            // "1 < x < 5" matematikte anlamlı ama burada (1 < x) önce true/false olur, sonra true < 5 anlamsız.
            throw ExpressionException.at(next.position(),
                    "karşılaştırmalar zincirlenemez; 'a < b && b < c' biçiminde yazın");
        }
        return result;
    }

    private Node additive() {
        Node left = multiplicative();
        while (peek().is("+") || peek().is("-")) {
            String op = next().text();
            left = new Binary(op, left, multiplicative());
        }
        return left;
    }

    private Node multiplicative() {
        Node left = unary();
        while (peek().is("*") || peek().is("/") || peek().is("%")) {
            String op = next().text();
            left = new Binary(op, left, unary());
        }
        return left;
    }

    private Node unary() {
        if (++depth > MAX_DEPTH) {
            throw ExpressionException.at(peek().position(), "formül çok iç içe (en fazla " + MAX_DEPTH + " düzey)");
        }
        Node result;
        if (accept("-")) {
            result = new Unary('-', unary());
        } else if (accept("!")) {
            result = new Unary('!', unary());
        } else {
            result = primary();
        }
        depth--;
        return result;
    }

    private Node primary() {
        Token token = next();
        return switch (token.kind()) {
            case VALUE -> new Literal(token.value());
            case REF -> new Ref(token.ref());
            case NAME -> call(token);
            case OP -> {
                if (token.is("(")) {
                    Node inner = or();
                    expect(")", "kapanmayan parantez; ')' bekleniyordu");
                    yield inner;
                }
                throw ExpressionException.at(token.position(), "beklenmeyen '" + token.text() + "'; burada bir değer bekleniyordu");
            }
            case END -> throw ExpressionException.at(token.position(), "formül eksik bitti; bir değer bekleniyordu");
        };
    }

    private Node call(Token name) {
        int[] arity = Expression.FUNCTIONS.get(name.text());
        if (!peek().is("(")) {
            // Parantezsiz bir ad: büyük ihtimalle süslü parantezleri unutulmuş bir değişken.
            throw ExpressionException.at(name.position(), "'" + name.text() + "' tanınmıyor. Değişkenler {{"
                    + name.text() + "}} biçiminde yazılır");
        }
        if (arity == null) {
            throw ExpressionException.at(name.position(), "bilinmeyen fonksiyon '" + name.text()
                    + "'. Kullanılabilenler: round(x, n), abs(x), min(a, b, ...), max(a, b, ...)");
        }
        index++; // "("
        List<Node> args = new ArrayList<>();
        if (!peek().is(")")) {
            do {
                args.add(or());
            } while (accept(","));
        }
        expect(")", name.text() + "( için kapanan parantez ')' bekleniyordu");
        if (args.size() < arity[0] || args.size() > arity[1]) {
            String expected = arity[0] == arity[1] ? String.valueOf(arity[0])
                    : arity[1] >= 20 ? "en az " + arity[0] : arity[0] + " ya da " + arity[1];
            throw ExpressionException.at(name.position(), name.text() + "() " + expected + " argüman alır, "
                    + args.size() + " verildi");
        }
        return new Call(name.text(), List.copyOf(args));
    }

    private Token peek() {
        return tokens.get(index);
    }

    private Token next() {
        Token token = tokens.get(index);
        if (token.kind() != Kind.END) {
            index++;
        }
        return token;
    }

    private boolean accept(String op) {
        if (peek().is(op)) {
            index++;
            return true;
        }
        return false;
    }

    private void expect(String op, String message) {
        if (!accept(op)) {
            throw ExpressionException.at(peek().position(), message);
        }
    }

    // ---- 1. Sözcüklere ayırma ----

    private static List<Token> tokenize(String s) {
        List<Token> tokens = new ArrayList<>();
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
            } else if (s.startsWith("{{", i)) {
                i = placeholder(s, i, tokens);
            } else if (isDigit(c)) {
                i = number(s, i, tokens);
            } else if (c == '\'' || c == '"') {
                i = string(s, i, tokens);
            } else if (Character.isLetter(c) || c == '_') {
                i = word(s, i, tokens);
            } else if (i + 1 < s.length() && TWO_CHAR_OPS.contains(s.substring(i, i + 2))) {
                tokens.add(new Token(Kind.OP, s.substring(i, i + 2), i, null, null));
                i += 2;
            } else if (ONE_CHAR_OPS.indexOf(c) >= 0) {
                tokens.add(new Token(Kind.OP, String.valueOf(c), i, null, null));
                i++;
            } else {
                throw ExpressionException.at(i, unknownCharacter(c));
            }
        }
        tokens.add(new Token(Kind.END, "", s.length(), null, null));
        return tokens;
    }

    private static int placeholder(String s, int start, List<Token> tokens) {
        Placeholders.Match match = Placeholders.matchAt(s, start);
        if (match == null) {
            throw ExpressionException.at(start, "değişken {{ad}} biçiminde yazılmalı, ör. {{data.tutar}}");
        }
        if (!match.ref().valid()) {
            throw ExpressionException.at(start, match.ref().problem());
        }
        tokens.add(new Token(Kind.REF, s.substring(start, match.end()), start, null, match.ref()));
        return match.end();
    }

    // 1000, 0.50. Üs (1e5) ve virgüllü yazım (0,50) yok: tutarlar hep noktayla yazılır.
    private static int number(String s, int start, List<Token> tokens) {
        int i = start;
        while (i < s.length() && isDigit(s.charAt(i))) {
            i++;
        }
        if (i < s.length() && s.charAt(i) == '.') {
            i++;
            if (i >= s.length() || !isDigit(s.charAt(i))) {
                throw ExpressionException.at(i, "ondalık noktadan sonra rakam gelmeli, ör. 0.50");
            }
            while (i < s.length() && isDigit(s.charAt(i))) {
                i++;
            }
        }
        if (i < s.length() && (Character.isLetter(s.charAt(i)) || s.charAt(i) == '_')) {
            throw ExpressionException.at(i, "sayıdan hemen sonra harf gelemez");
        }
        String text = s.substring(start, i);
        tokens.add(new Token(Kind.VALUE, text, start, new Value.Num(Value.checked(new BigDecimal(text))), null));
        return i;
    }

    // 'EFT' ya da "EFT". Ters bölü sonraki karakteri olduğu gibi alır: 'O\'Brien'.
    private static int string(String s, int start, List<Token> tokens) {
        char quote = s.charAt(start);
        StringBuilder value = new StringBuilder();
        int i = start + 1;
        while (true) {
            if (i >= s.length()) {
                throw ExpressionException.at(start, "kapanmayan tırnak");
            }
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                value.append(s.charAt(i + 1));
                i += 2;
            } else if (c == quote) {
                i++;
                break;
            } else {
                value.append(c);
                i++;
            }
        }
        if (value.indexOf("{{") >= 0) {
            // '{{x}}' metin olarak kalır, değeri gelmez; bu da büyük ihtimalle kullanıcının istediği değil.
            throw ExpressionException.at(start, "tırnak içinde değişken kullanılamaz; tırnaksız yazın: {{ad}} == 'EFT'");
        }
        tokens.add(new Token(Kind.VALUE, s.substring(start, i), start, new Value.Text(value.toString()), null));
        return i;
    }

    // true, false, null ya da fonksiyon adı (round, abs, min, max).
    private static int word(String s, int start, List<Token> tokens) {
        int i = start;
        while (i < s.length() && (Character.isLetterOrDigit(s.charAt(i)) || s.charAt(i) == '_')) {
            i++;
        }
        String word = s.substring(start, i);
        if (i < s.length() && s.charAt(i) == '.') {
            // data.tutar, steps.once.bakiye: süslü parantezleri unutulmuş bir değişken.
            int end = i;
            while (end < s.length() && (Character.isLetterOrDigit(s.charAt(end)) || s.charAt(end) == '_'
                    || s.charAt(end) == '.')) {
                end++;
            }
            String path = s.substring(start, end);
            throw ExpressionException.at(start, "'" + path + "' tanınmıyor. Değişkenler {{" + path + "}} biçiminde yazılır");
        }
        if (WORD_OPS.containsKey(word)) {
            throw ExpressionException.at(start, "'" + word + "' yerine " + WORD_OPS.get(word) + " yazın");
        }
        Value literal = switch (word) {
            case "true" -> new Value.Bool(true);
            case "false" -> new Value.Bool(false);
            case "null" -> Value.Null.INSTANCE;
            default -> null;
        };
        tokens.add(literal == null
                ? new Token(Kind.NAME, word, start, null, null)
                : new Token(Kind.VALUE, word, start, literal, null));
        return i;
    }

    private static String unknownCharacter(char c) {
        return switch (c) {
            case '=' -> "eşitlik için == yazın";
            case '&' -> "'ve' için && yazın";
            case '|' -> "'veya' için || yazın";
            case '$' -> "yanıttaki alanlar formülde doğrudan kullanılamaz. Alanı 'Değişken çekme' ile bir değişkene"
                    + " alın, formülde {{ad}} ile kullanın";
            case '{', '}' -> "değişkenler çift süslü parantezle yazılır: {{ad}}";
            case '.' -> "ondalık sayı rakamla başlamalı (0.50); değişkenler {{data.tutar}} biçiminde yazılır";
            default -> "beklenmeyen karakter '" + c + "'";
        };
    }

    // Yalnızca 0-9. Character.isDigit başka yazı sistemlerinin rakamlarını da (Arapça ٣ gibi) rakam sayardı.
    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }
}
