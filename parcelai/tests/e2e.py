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

adb("install", "-r", sys.argv[1])
adb("shell", "pm", "grant", "com.mafiizz.parcelai", "android.permission.POST_NOTIFICATIONS")
adb("shell", "am", "start", "-n", "com.mafiizz.parcelai/.MainActivity")
time.sleep(6)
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
tap("Continuar"); tap("Recomendado"); find("NÃO envia"); shot("2-resumo"); step("preparar Pix escolhendo a origem")
tap("Copiar chave e abrir banco"); find("Preparado, não confirmado"); step("Pix salvo no histórico")

tap("Início"); tap("Pagar por aproximação")
type_in("Valor da compra", "10")
tap("Recomendar cartão"); find("Use este cartão"); shot("3-recomendado"); step("recomendar cartão")
tap("Abrir carteira"); shot("4-carteira"); find("Use este cartão"); step("botão da carteira não quebra (emulador sem Google Wallet)")

adb("shell", "am", "force-stop", "com.mafiizz.parcelai")
adb("shell", "am", "start", "-n", "com.mafiizz.parcelai/.MainActivity")
time.sleep(5)
find("BancoTeste"); step("dados criptografados continuam após reabrir")
