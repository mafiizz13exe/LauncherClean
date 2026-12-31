"""Fluxo principal no emulador, tocando nos botões pelo texto (adb + uiautomator)."""
import re, subprocess, sys, time, xml.etree.ElementTree as ET

def adb(*a):
    return subprocess.run(["adb", *a], capture_output=True, text=True).stdout

def nodes():
    adb("shell", "uiautomator", "dump", "/sdcard/u.xml")
    xml = adb("shell", "cat", "/sdcard/u.xml")
    return list(ET.fromstring(xml).iter("node")) if xml.startswith("<?xml") else []

def find(txt, scrolls=8, cls=""):
    for _ in range(scrolls):
        for n in nodes():
            if txt.lower() in n.get("text", "").lower() and cls in n.get("class", ""):
                return n
        adb("shell", "input", "swipe", "500", "1500", "500", "800", "300")
        time.sleep(1)
    shot("falha")
    print("NA TELA:", [n.get("text") for n in nodes() if n.get("text")], flush=True)
    sys.exit("NÃO ACHEI: " + txt)

def tap(txt, cls=""):
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", find(txt, cls=cls).get("bounds")))
    adb("shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))
    time.sleep(1.5)

def type_in(hint, value):
    tap(hint, "EditText")
    adb("shell", "input", "text", value)
    time.sleep(0.5)
    find(value, 1, "EditText")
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
    tap("Adicionar banco"); tap("+ Banco"); type_in("Nome do banco", "BancoAntigo"); tap("Salvar")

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

tap("Adicionar banco/cartão"); tap("+ Banco")
type_in("Nome do banco", "BancoTeste")
type_in("Saldo atual", "500")
tap("Salvar"); find("BancoTeste"); step("adicionar banco")

tap("Bancos"); tap("+ Cartão")
type_in("Apelido", "CartaoTeste")
type_in("Limite total", "2000")
type_in("Dia de vencimento", "10")
tap("Salvar"); find("CartaoTeste"); step("adicionar cartão")

tap("Início"); tap("Novo Pix")
type_in("Chave Pix", "teste@exemplo.com")
type_in("Valor (vazio", "25")
tap("Continuar"); tap("Recomendado"); find("PREPARA"); shot("2-resumo"); step("preparar Pix escolhendo a origem")
find("br.gov.bcb.pix"); tap("Pagar com BancoTeste"); find("Preparado"); step("Pix salvo no histórico como preparado")

# aponta o banco de teste para um app que existe no emulador, para testar abrir e voltar
tap("Ajustes"); tap("Apps dos bancos")
tap("App de BancoTeste", "EditText"); adb("shell", "input", "text", "com.android.settings"); time.sleep(0.5)
if "mInputShown=true" in adb("shell", "dumpsys", "input_method"):
    adb("shell", "input", "keyevent", "4"); time.sleep(1)
tap("Salvar apps", "Button")
tap("Início"); tap("Novo Pix")
type_in("Chave Pix", "teste@exemplo.com"); type_in("Valor (vazio", "7")
tap("Continuar", "Button"); tap("Recomendado"); tap("Pagar com BancoTeste"); time.sleep(3)
assert "com.android.settings" in adb("shell", "dumpsys", "activity", "activities").split("ResumedActivity")[1][:200], "não abriu o app"
adb("shell", "input", "keyevent", "4"); time.sleep(3)
find("Você pagou", 1); step("abre o app configurado e pergunta se pagou ao voltar")
tap("Sim, pagou"); tap("Só marcar"); find("Pago"); step("marcar como pago")
tap("Início"); find("Neon"); find("PicPay"); step("Neon e PicPay pré-cadastrados após atualizar")

tap("Início"); tap("Pagar por aproximação")
type_in("Valor da compra", "10")
tap("Recomendar cartão"); find("Use este cartão"); shot("3-recomendado"); step("recomendar cartão")
tap("Abrir carteira"); shot("4-carteira"); find("Use este cartão"); step("botão da carteira não quebra (emulador sem Google Wallet)")

adb("shell", "am", "force-stop", "com.mafiizz.parcelai")
adb("shell", "am", "start", "-n", "com.mafiizz.parcelai/.MainActivity")
time.sleep(5)
find("BancoTeste"); step("dados criptografados continuam após reabrir")

# Open Finance com credenciais falsas: chega na API real e mostra o erro por banco, sem travar.
tap("Ajustes"); tap("Open Finance"); find("Passo a passo"); step("tela Open Finance")
type_in("Client ID", "idfalso")
tap("Client Secret", "EditText"); adb("shell", "input", "text", "segredofalso"); time.sleep(0.5)
if "mInputShown=true" in adb("shell", "dumpsys", "input_method"):
    adb("shell", "input", "keyevent", "4"); time.sleep(1)
tap("Salvar credenciais")
type_in("Apelido", "Falso")
type_in("itemId", "00000000-0000-0000-0000-000000000000")
tap("Adicionar conexão"); tap("Sincronizar agora", "Button"); time.sleep(12)
find("recusados", 14); shot("5-erro-pluggy"); step("erro da Pluggy real aparece no banco e o app segue funcionando")
