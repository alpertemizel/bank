package com.demir.testhub.expression;

import com.demir.testhub.expression.Value.Bool;
import com.demir.testhub.expression.Value.Num;
import com.demir.testhub.variable.TemplateResolver;
import com.demir.testhub.variable.TypedValue;
import com.demir.testhub.variable.VariableRef;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Formül: bir değeri hesaplayan küçük bir ifade. Ör. ödeme sonrası beklenen bakiye:
 *
 *   {{steps.once.bakiye}} - {{data.tutar}} - {{data.masraf}}
 *
 * Neden kendi dilimiz? Spring'in hazır ifade dili SpEL, Java sınıflarına ve metotlarına erişebilir: test yazan biri
 * formüle "Runtime.exec(...)" gibi bir şey yazıp sunucuda komut çalıştırabilirdi. Burada yalnızca aşağıdaki öğeler
 * tanınır ("allowlist"); başka her şey sözdizimi hatasıdır:
 *
 *   sayılar          1000, 0.50, -3              (ondalık ayırıcı nokta; hesap BigDecimal ile, kuruş kaymaz)
 *   metinler         'EFT' ya da "EFT"
 *   sabitler         true, false, null
 *   değişkenler      {{ad}}, {{data.x}}, {{steps.adim.x}}, {{env.x}}, {{run.id}}, {{fn.timestamp()}} ...
 *   aritmetik        +  -  *  /  %  ve parantez     (çarpma/bölme önce; aynı düzeydekiler soldan sağa)
 *   karşılaştırma    ==  !=  <  <=  >  >=
 *   mantık           &&  ||  !                      (&&: sol yanlışsa sağ hiç hesaplanmaz)
 *   fonksiyonlar     round(x, n)  abs(x)  min(a, b, ...)  max(a, b, ...)
 *
 * Değişkenin değeri formüle METİN olarak yapıştırılmaz, bir değer olarak girer. Değeri "1) || (1" olan bir değişken
 * formülün anlamını değiştiremez (SQL injection'daki hatanın tersi: değer asla kod olarak okunmaz).
 *
 * Kullanım: Expression.parse(metin) bir kez ayrıştırır (kaydederken sözdizimi denetimi de budur),
 * evaluate(lookup) değişkenlerin o anki değerleriyle hesaplar.
 */
public final class Expression {

    /** Formülün en fazla uzunluğu (karakter). */
    public static final int MAX_LENGTH = 1000;

    // Bölmede kaç anlamlı basamak tutulur: 34 (IEEE 754 decimal128). 10 / 3 = 3.333...3 (34 basamak).
    // round(10 / 3, 2) ile kuruşa yuvarlanır.
    private static final MathContext DIVISION = MathContext.DECIMAL128;

    /** İzinli fonksiyonlar → alabilecekleri en az ve en çok argüman sayısı. */
    static final Map<String, int[]> FUNCTIONS = Map.of(
            "round", new int[]{1, 2},
            "abs", new int[]{1, 1},
            "min", new int[]{2, 20},
            "max", new int[]{2, 20});

    /** round(x, n): n en fazla bu kadar ondalık basamak. */
    private static final int MAX_ROUND_SCALE = 20;

    /**
     * Ayrıştırılmış formülün ağacı (AST, "abstract syntax tree"). "2 + 3 * 4" şöyle tutulur:
     *
     *        +
     *       / \
     *      2   *
     *         / \
     *        3   4
     *
     * Çarpma ağaçta daha aşağıda olduğu için önce hesaplanır; işlem önceliği ağacın şeklinde saklıdır.
     */
    sealed interface Node {
    }

    record Literal(Value value) implements Node {
    }

    record Ref(VariableRef ref) implements Node {
    }

    /** @param op '-' (eksi işareti) ya da '!' (değil) */
    record Unary(char op, Node operand) implements Node {
    }

    record Binary(String op, Node left, Node right) implements Node {
    }

    record Call(String name, List<Node> args) implements Node {
    }

    private final String text;
    private final Node root;

    Expression(String text, Node root) {
        this.text = text;
        this.root = root;
    }

    /**
     * Formülü ayrıştırır. Değişkenlerin değerine bakmaz; yalnızca yazım doğru mu.
     *
     * @throws ExpressionException yazım hatası (kaçıncı karakterde olduğu mesajda)
     */
    public static Expression parse(String text) {
        return new ExpressionParser(text).parse();
    }

    public String text() {
        return text;
    }

    /**
     * Formülü hesaplar.
     *
     * @param lookup değişkenlerin değeri (çalıştırma bağlamı); bulunamayan değişken hata
     * @throws ExpressionException hesaplanamadı: tanımsız değişken, sayı olmayan değerle hesap, sıfıra bölme...
     */
    public TypedValue evaluate(TemplateResolver.Lookup lookup) {
        return Value.toTyped(eval(root, lookup));
    }

    // Ağacı yukarıdan aşağı gezen yorumlayıcı (interpreter): her düğüm önce çocuklarını hesaplar.
    private static Value eval(Node node, TemplateResolver.Lookup lookup) {
        return switch (node) {
            case Literal literal -> literal.value();
            case Ref ref -> {
                TypedValue value = lookup.find(ref.ref());
                if (value == null) {
                    throw new ExpressionException("Tanımsız değişken: {{" + ref.ref().raw() + "}}");
                }
                yield Value.of(value);
            }
            case Unary unary -> unary.op() == '!'
                    ? new Bool(!Value.bool(eval(unary.operand(), lookup), "'!' işleminde değer"))
                    : new Num(Value.number(eval(unary.operand(), lookup), "Eksi işaretinden sonraki değer").negate());
            case Binary binary -> binary(binary, lookup);
            case Call call -> call(call, lookup);
        };
    }

    private static Value binary(Binary node, TemplateResolver.Lookup lookup) {
        String op = node.op();
        // Mantık işlemleri kısa devre (short-circuit): sonuç soldan belliyse sağ taraf hesaplanmaz.
        // Böylece "{{tip}} == 'EFT' && {{eftNo}} != null" gibi bir formülde sağ taraf yalnızca gerektiğinde okunur.
        if (op.equals("&&")) {
            return new Bool(Value.bool(eval(node.left(), lookup), "'&&' işleminin sol tarafı")
                    && Value.bool(eval(node.right(), lookup), "'&&' işleminin sağ tarafı"));
        }
        if (op.equals("||")) {
            return new Bool(Value.bool(eval(node.left(), lookup), "'||' işleminin sol tarafı")
                    || Value.bool(eval(node.right(), lookup), "'||' işleminin sağ tarafı"));
        }
        Value left = eval(node.left(), lookup);
        Value right = eval(node.right(), lookup);
        return switch (op) {
            case "==" -> new Bool(Value.same(left, right));
            case "!=" -> new Bool(!Value.same(left, right));
            case "<", "<=", ">", ">=" -> new Bool(compare(op, left, right));
            default -> new Num(Value.checked(arithmetic(op, number(left, op, "sol"), number(right, op, "sağ"))));
        };
    }

    private static BigDecimal number(Value value, String op, String side) {
        return Value.number(value, "'" + op + "' işleminin " + side + " tarafı");
    }

    private static boolean compare(String op, Value left, Value right) {
        int cmp = number(left, op, "sol").compareTo(number(right, op, "sağ"));
        return switch (op) {
            case "<" -> cmp < 0;
            case "<=" -> cmp <= 0;
            case ">" -> cmp > 0;
            default -> cmp >= 0;
        };
    }

    private static BigDecimal arithmetic(String op, BigDecimal a, BigDecimal b) {
        return switch (op) {
            case "+" -> a.add(b);
            case "-" -> a.subtract(b);
            case "*" -> a.multiply(b);
            case "/" -> {
                if (b.signum() == 0) {
                    throw new ExpressionException("Sıfıra bölme");
                }
                // 10 / 4 = 2.5 tam çıkar; 10 / 3 sonsuz devreder, 34 basamakta kesilir. stripTrailingZeros:
                // 6 / 2 sonucu "3.000..." değil "3" görünsün.
                BigDecimal result = a.divide(b, DIVISION).stripTrailingZeros();
                yield result.scale() > Value.MAX_DIGITS ? result.setScale(Value.MAX_DIGITS, RoundingMode.HALF_UP) : result;
            }
            case "%" -> {
                if (b.signum() == 0) {
                    throw new ExpressionException("Sıfıra bölme (%)");
                }
                yield a.remainder(b);
            }
            default -> throw new IllegalStateException("Bilinmeyen işlem: " + op);
        };
    }

    private static Value call(Call call, TemplateResolver.Lookup lookup) {
        List<BigDecimal> args = new ArrayList<>();
        for (int i = 0; i < call.args().size(); i++) {
            args.add(Value.number(eval(call.args().get(i), lookup), call.name() + "() fonksiyonunun " + (i + 1) + ". argümanı"));
        }
        return new Num(switch (call.name()) {
            case "abs" -> args.getFirst().abs();
            case "min" -> args.stream().reduce(BigDecimal::min).orElseThrow();
            case "max" -> args.stream().reduce(BigDecimal::max).orElseThrow();
            case "round" -> round(args);
            default -> throw new IllegalStateException("Bilinmeyen fonksiyon: " + call.name());
        });
    }

    /**
     * round(x) tamsayıya, round(x, 2) kuruşa yuvarlar. Yarım değerler yukarı (sıfırdan uzağa): 2.345 → 2.35,
     * -2.345 → -2.35 (RoundingMode.HALF_UP, okulda öğrenilen yuvarlama).
     */
    private static BigDecimal round(List<BigDecimal> args) {
        int scale = 0;
        if (args.size() == 2) {
            BigDecimal n = args.get(1);
            if (n.stripTrailingZeros().scale() > 0 || n.signum() < 0 || n.compareTo(BigDecimal.valueOf(MAX_ROUND_SCALE)) > 0) {
                throw new ExpressionException("round(x, n): n 0 ile " + MAX_ROUND_SCALE + " arasında bir tamsayı olmalı");
            }
            scale = n.intValueExact();
        }
        return args.getFirst().setScale(scale, RoundingMode.HALF_UP);
    }
}
