# Parcelaí Pessoal

Painel pessoal de bancos e cartões. **Não movimenta dinheiro, não pede senha e não tem permissão de internet.**

## Compilar
Push na branch `parcelai-pessoal` (GitHub Actions), ou dentro de `parcelai/`: `gradle assembleRelease` (JDK 17, Gradle 8.9, Android SDK 34).

## Instalar
No celular (Android 8 ou mais novo), abra Releases → **Parcelaí Pessoal** → baixe `ParcelaiPessoal.apk` → permita "instalar apps desconhecidos".

## Telas
- **Início:** totais (só contas em BRL; outras moedas aparecem separadas, sem conversão), alertas, saldos (toque para atualizar).
- **Bancos:** contas, cartões e cofrinhos; marcar fatura como paga.
- **Novo Pix:** chave, copia e cola ou QR; escolha da origem; simulação de 1 a 12x; copia e abre o banco.
- **Aproximação:** recomenda o cartão (na carteira, vencimento mais distante, menor uso) e abre o Google Wallet.
- **Histórico:** filtros por mês e banco/cartão, total do mês por cartão, desfazer.
- **Ajustes:** trava, saldo mínimo, exportar/importar JSON, apagar tudo.

## Segurança
Dados em um arquivo criptografado com AES-GCM (chave no Android Keystore). O backup JSON **não** é criptografado.

## Limitações
- Saldos, limites e faturas são manuais.
- Uma única "fatura atual" por cartão: compras depois do fechamento somam nela.
- QR dinâmico sem valor embutido: o app não consulta o banco, informe o valor.
- A assinatura usa o keystore que já está no repositório (público).
