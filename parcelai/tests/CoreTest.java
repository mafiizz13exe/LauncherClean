import com.mafiizz.parcelai.Core;
import java.time.LocalDate;

public class CoreTest {
    static void eq(Object a, Object b) { if (!java.util.Objects.equals(a, b)) throw new AssertionError(a + " != " + b); }
    static String f(String id, String v) { return id + String.format("%02d", v.length()) + v; }

    public static void main(String[] x) {
        eq(Core.parseMoney("1.234,56"), 123456L);
        eq(Core.parseMoney("R$ 930"), 93000L);
        eq(Core.parseMoney("12.5"), 1250L);
        eq(Core.parseMoney("1.000"), 100000L);
        eq(Core.parseMoney(""), null);
        eq(Core.plain(-105), "-1,05");
        eq(Core.crc16("123456789"), 0x29B1);
        String body = f("00", "01") + f("26", f("00", "br.gov.bcb.pix") + f("01", "teste@exemplo.com"))
                + f("54", "25.90") + f("59", "LOJA TESTE") + "6304";
        Core.Pix p = Core.parseBrCode(body + String.format("%04X", Core.crc16(body)));
        eq(p.key, "teste@exemplo.com"); eq(p.name, "LOJA TESTE"); eq(p.value, 2590L);
        try { Core.parseBrCode(body + "0000"); throw new AssertionError("aceitou CRC errado"); }
        catch (IllegalArgumentException ok) { }
        eq(Core.dueFor(LocalDate.of(2026, 12, 31), 0, 10), LocalDate.of(2027, 1, 10));
        eq(Core.dueFor(LocalDate.of(2026, 12, 5), 3, 10), LocalDate.of(2027, 1, 10));
        eq(Core.dueFor(LocalDate.of(2026, 12, 2), 3, 10), LocalDate.of(2026, 12, 10));
        eq(Core.dueFor(LocalDate.of(2027, 2, 1), 0, 31), LocalDate.of(2027, 2, 28));
        eq(Core.installment(10000, 0, 3), 3334L);
        eq(Core.installment(100000, 2, 12), 9456L);
        // exemplo oficial do Banco Central (Manual de Padrões para Iniciação do Pix)
        eq(Core.brCode("123e4567-e12b-12d1-a456-426655440000", 0, "Fulano de Tal", "BRASILIA", ""),
                "00020126580014br.gov.bcb.pix0136123e4567-e12b-12d1-a456-4266554400005204000053039865802BR5913Fulano de Tal6008BRASILIA62070503***63041D3D");
        Core.Pix g = Core.parseBrCode(Core.brCode("+5547999999999", 123456, "José da Conceição", "São Paulo", "móveis"));
        eq(g.key, "+5547999999999"); eq(g.value, 123456L); eq(g.name, "Jose da Conceicao");
        String longDesc = Core.brCode("123e4567-e12b-12d1-a456-426655440000", 1, "", "", "x".repeat(200));
        eq(Core.parseBrCode(longDesc).value, 1L); eq(longDesc.substring(6, 10), "2699");
        eq(Core.key("529.982.247-25", "Automático").value, "52998224725");
        eq(Core.key("529.982.247-25", "Automático").warning, null);
        eq(Core.key("(47) 99999-9999", "Automático").value, "+5547999999999");
        eq(Core.key("11.222.333/0001-81", "Automático").warning, null);
        eq(Core.key("12.ABC.345/01DE-35", "CNPJ").warning, null);
        eq(Core.key("A@B.com", "Automático").value, "a@b.com");
        eq(Core.key("52998224724", "CPF").warning != null, true);
        System.out.println("Core OK");
    }
}
