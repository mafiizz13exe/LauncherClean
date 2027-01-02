# Parcelaí Pessoal

Painel pessoal de bancos e cartões. **Não movimenta dinheiro e não pede senha de banco.** A internet é usada só para ler a API da Pluggy, quando configurada.

## Compilar
Push na branch `parcelai-pessoal` (GitHub Actions), ou dentro de `parcelai/`: `gradle assembleRelease` (JDK 17, Gradle 8.9, Android SDK 34).

## Instalar
No celular (Android 8 ou mais novo), abra Releases → **Parcelaí Pessoal** → baixe `ParcelaiPessoal.apk` → permita "instalar apps desconhecidos".

## Telas
- **Início:** totais (só contas em BRL; outras moedas aparecem separadas, sem conversão), alertas, saldos (toque para atualizar).
- **Bancos:** contas, cartões e cofrinhos; marcar fatura como paga.
- **Novo Pix:** chave (gera BR Code estático), copia e cola ou QR (usados sem alteração); recebedores salvos; escolha do banco; “Pagar com” copia o código e abre o app. Pacotes em Ajustes → Apps dos bancos.
- **Aproximação:** recomenda o cartão (na carteira, vencimento mais distante, menor uso) e abre o Google Wallet.
- **Histórico:** filtros por mês e banco/cartão, total do mês por cartão, desfazer.
- **Ajustes:** trava, saldo mínimo, exportar/importar JSON, apagar tudo.

## Faturas
`Fatura.java`: fechada (`/bills`, a vencer) → senão aberta estimada (transações sem `billId` do ciclo em `billForecastDate`; sem previsão, datas entre fechamentos) → senão manual → senão "não informada". O mês de `billForecastDate` varia por banco, então é calibrado pelas transações já faturadas quando existem. Menu do cartão → Diagnóstico da fatura.

## Open Finance
Ajustes → Open Finance (Pluggy). Passo a passo dentro da tela. Sincroniza ao abrir (no máximo a cada 6 h) ou pelo botão. Credenciais ficam em `pluggy.bin`, criptografado, fora do backup.
Para testar contra o Sandbox no Actions, crie os secrets `PLUGGY_CLIENT_ID`, `PLUGGY_CLIENT_SECRET` e `PLUGGY_SANDBOX_ITEM_ID`.

## Visual (2.0)
Sistema visual em `Ui.java` e ícones próprios em `res/drawable/ic_*.xml`. Puxe para atualizar em Início e Bancos. Olho no cabeçalho oculta saldos. Ajustes controla vibração e animações.

## Segurança
Dados em um arquivo criptografado com AES-GCM (chave no Android Keystore). O backup JSON **não** é criptografado.

## Limitações
- Sem Pluggy, tudo é manual. Com Pluggy: saldo, limite, limite usado, fatura (fechada ou estimada) e extrato de 30 dias; cofrinhos continuam manuais.
- Fatura automática vencida não gera alerta (o app não confirma pagamento pela API).
- Uma única "fatura atual" por cartão: compras depois do fechamento somam nela.
- QR dinâmico sem valor embutido: o app não consulta o banco, informe o valor.
- A assinatura usa o keystore que já está no repositório (público).
