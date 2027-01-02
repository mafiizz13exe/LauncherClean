"""Fluxo principal no emulador, tocando nos botões pelo texto (adb + uiautomator)."""
import re, subprocess, sys, time, xml.etree.ElementTree as ET

def adb(*a):
    return subprocess.run(["adb", *a], capture_output=True, text=True).stdout

def nodes():
    adb("shell", "uiautomator", "dump", "/sdcard/u.xml")
    xml = adb("shell", "cat", "/sdcard/u.xml")
    return list(ET.fromstring(xml).iter("node")) if xml.startswith("<?xml") else []

def find(txt, scrolls=8, cls="", exact=False):
    for _ in range(scrolls):
        tree = nodes()
        if any("isn't responding" in n.get("text", "") for n in tree):  # ANR do launcher do emulador
            for n in tree:
                if n.get("text") == "Wait":
                    x1, y1, x2, y2 = map(int, re.findall(r"\d+", n.get("bounds")))
                    adb("shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))
                    time.sleep(3)
            tree = nodes()
        for n in tree:
            got = [n.get("text", "").lower(), n.get("content-desc", "").lower()]
            if (txt.lower() in got if exact else any(txt.lower() in g for g in got)) and cls in n.get("class", ""):
                return n
        adb("shell", "input", "swipe", "500", "1500", "500", "800", "300")
        time.sleep(1)
    shot("falha")
    print("NA TELA:", [n.get("text") for n in nodes() if n.get("text")], flush=True)
    sys.exit("NÃO ACHEI: " + txt)

def tap(txt, cls="", exact=False):
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", find(txt, cls=cls, exact=exact).get("bounds")))
    adb("shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))
    time.sleep(1.5)

def type_in(hint, value, shown=None):
    tap(hint, "EditText")
    adb("shell", "input", "text", value)
    time.sleep(0.5)
    find(shown or value, 1, "EditText")
    if "mInputShown=true" in adb("shell", "dumpsys", "input_method"):
        adb("shell", "input", "keyevent", "4")
        time.sleep(1)

def shot(name):
    with open(f"shots/{name}.png", "wb") as f:
        f.write(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout)

def step(msg):
    print("OK:", msg, flush=True)

import os
if os.path.exists("old.apk"):
    adb("install", "old.apk")
    adb("shell", "pm", "grant", "com.mafiizz.parcelai", "android.permission.POST_NOTIFICATIONS")
    adb("shell", "am", "start", "-n", "com.mafiizz.parcelai/.MainActivity")
    time.sleep(6)
    tap_old = True
else:
    tap_old = False

def add_old():
    if any(n.get("content-desc") == "aba Bancos" for n in nodes()):
        tap("aba Bancos"); tap("Adicionar banco", "Button")
    else:
        tap("Adicionar banco"); tap("+ Banco")
    type_in("Nome do banco", "BancoAntigo"); tap("Salvar", "Button")

if tap_old:
    add_old()
    adb("shell", "am", "force-stop", "com.mafiizz.parcelai")
assert "Success" in adb("install", "-r", sys.argv[1]), "falha ao instalar"
adb("shell", "pm", "grant", "com.mafiizz.parcelai", "android.permission.POST_NOTIFICATIONS")
adb("shell", "am", "start", "-n", "com.mafiizz.parcelai/.MainActivity")
time.sleep(6)
if tap_old:
    find("BancoAntigo"); step("atualização por cima mantém os dados")
    adb("shell", "am", "force-stop", "com.mafiizz.parcelai")
    adb("shell", "am", "start", "-n", "com.mafiizz.parcelai/.MainActivity")
    time.sleep(5)
find("Total em contas"); shot("1-inicio"); step("app abre no painel")

tap("aba Bancos"); tap("Adicionar banco", "Button"); shot("2-bancos-form")
type_in("Nome do banco", "BancoTeste")
type_in("Saldo atual", "50000", "500,00")
tap("Salvar", "Button"); find("BancoTeste"); step("adicionar banco com máscara de dinheiro")

tap("aba Bancos"); tap("Adicionar cartão", "Button")
type_in("Apelido", "CartaoTeste")
type_in("Limite total", "200000", "2.000,00")
type_in("Limite usado", "50000", "500,00")
tap("Dia de vencimento", "EditText"); tap("10", exact=True)
tap("Salvar", "Button"); find("CartaoTeste"); shot("3-bancos"); step("adicionar cartão com seletor de dia")
find("Fatura não informada"); shot("3b-sem-fatura"); step("limite usado sem fatura não vira R$ 0,00")
tap("aba Início"); find("sem valor"); step("total de faturas avisa que está incompleto")

def pix(value, shown):
    tap("aba Início"); tap("Novo Pix")
    type_in("Valor do Pix", value, shown)
    type_in("Chave Pix ou", "teste@exemplo.com")
    tap("Continuar", "Button"); tap("BancoTeste"); tap("Continuar", "Button")

pix("2500", "25,00")
find("PREPARA"); shot("4-confirmar")
find("br.gov.bcb.pix"); tap("Pagar com BancoTeste", "Button"); find("Código copiado"); shot("5-sucesso")
tap("Ver no histórico", "Button"); find("Preparado"); shot("6-historico"); step("preparar Pix e salvar como preparado")

tap("aba Ajustes"); shot("7-ajustes"); tap("Apps dos bancos")
tap("App de BancoTeste", "EditText"); adb("shell", "input", "text", "com.android.settings"); time.sleep(0.5)
if "mInputShown=true" in adb("shell", "dumpsys", "input_method"):
    adb("shell", "input", "keyevent", "4"); time.sleep(1)
tap("Salvar apps", "Button")
pix("700", "7,00")
tap("Pagar com BancoTeste", "Button"); tap("Abrir BancoTeste", "Button"); time.sleep(3)
assert "com.android.settings" in adb("shell", "dumpsys", "activity", "activities").split("ResumedActivity")[1][:200], "não abriu o app"
adb("shell", "input", "keyevent", "4"); time.sleep(3)
find("Você pagou", 1); step("abre o app configurado e pergunta se pagou ao voltar")
tap("Sim, pagou"); tap("Só marcar"); tap("aba Histórico"); find("Pago", exact=True); step("marcar como pago")
tap("aba Início"); shot("8-inicio-com-dados")
tap("aba Início"); tap("Mostrar ou ocultar"); find("••••"); step("ocultar valores")
tap("Mostrar ou ocultar")

tap("Aproximação")
type_in("Valor da compra", "1000", "10,00")
tap("Recomendar cartão", "Button"); find("Use este cartão"); step("recomendar cartão")
tap("Abrir carteira", "Button"); find("Use este cartão"); step("botão da carteira não quebra (emulador sem Google Wallet)")

adb("shell", "am", "force-stop", "com.mafiizz.parcelai")
adb("shell", "am", "start", "-n", "com.mafiizz.parcelai/.MainActivity")
time.sleep(5)
find("BancoTeste"); step("dados criptografados continuam após reabrir")

tap("aba Ajustes"); tap("Conexão automática"); find("Passo a passo"); step("tela Open Finance")
type_in("Client ID", "idfalso")
tap("Client Secret", "EditText"); adb("shell", "input", "text", "segredofalso"); time.sleep(0.5)
if "mInputShown=true" in adb("shell", "dumpsys", "input_method"):
    adb("shell", "input", "keyevent", "4"); time.sleep(1)
tap("Salvar credenciais")
type_in("Apelido", "Falso")
type_in("itemId", "00000000-0000-0000-0000-000000000000")
tap("Adicionar conexão"); tap("Sincronizar agora", "Button"); time.sleep(12)
find("recusados", 14); shot("9-erro-pluggy"); step("erro da Pluggy real aparece no banco e o app segue funcionando")

adb("shell", "settings", "put", "system", "font_scale", "1.3")
adb("shell", "am", "force-stop", "com.mafiizz.parcelai")
adb("shell", "am", "start", "-n", "com.mafiizz.parcelai/.MainActivity")
time.sleep(5)
find("Patrimônio"); shot("10-fonte-grande"); find("Novo Pix"); step("fonte do sistema em 130%")

adb("shell", "settings", "put", "system", "font_scale", "1.0")
adb("shell", "pm", "clear", "com.mafiizz.parcelai")
adb("shell", "pm", "grant", "com.mafiizz.parcelai", "android.permission.POST_NOTIFICATIONS")
adb("shell", "am", "start", "-n", "com.mafiizz.parcelai/.MainActivity")
time.sleep(5)
find("Neon"); find("PicPay"); step("instalação limpa traz Neon e PicPay")
