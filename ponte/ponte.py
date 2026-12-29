"""Ponte entre a placa (firmware XiaoZhi, sem alterações) e a app GymTracker.

placa --voz--> ponte --texto--> app --resultado--> ponte --olhos e texto--> placa

A ponte não interpreta treinos: isso é trabalho da app. Aqui só se ouve, transcreve e guarda.
"""
import argparse
import asyncio
import hmac
import json
import logging
import os
import pathlib
import re
import secrets
import time
import uuid

import aiohttp
from aiohttp import web

import fala
from armazem import Armazem

PASTA = pathlib.Path(__file__).parent
ESPERA_APP_S = 3.0       # tempo que a placa espera pela leitura da app
APP_VIVA_S = 10.0        # sem pedidos da app há mais tempo do que isto, nem se espera por ela
LER_S = 4.0              # tempo que a resposta fica no ecrã
SEM_FALA_S = 30.0        # fecha a conversa se ninguém falar
REPETIR_S = 15.0         # intervalo entre tentativas de transcrever o que ficou guardado
MAX_RECUSAS = 20         # pedidos com código errado aceites por minuto; os certos passam sempre
MAX_TRANSCRICOES = 150   # por dia, para ninguém gastar os pedidos da Groq
ACORDAR_S = 600.0        # o alojamento grátis adormece ao fim de 15 min sem pedidos, e perde os dados
ACORDAR_MAX_H = 12       # depois disto, um registo esquecido já não o mantém acordado
CHAVES = ("CODIGO_PLACA", "TOKEN_APP", "GROQ_API_KEY")
log = logging.getLogger("ponte")

# A placa tem uma só linha, no fundo de um ecrã redondo: um texto comprido fica com as pontas cortadas.
CONSELHO = re.compile(r"(.+): (?:(experimenta|mantém|desce para) (\d+(?:,\d+)? kg)|(não faças|sem sugestão))\.")
VERBO_CURTO = {"experimenta": "Sobe", "mantém": "Mantém", "desce para": "Desce"}


def para_a_placa(texto):
    """Parte um conselho de peso em textos curtos, com o peso primeiro. O resto fica como veio."""
    conselho = CONSELHO.fullmatch(texto)
    if not conselho:
        return [texto]
    exercicio, verbo, peso, sem_peso = conselho.groups()
    return [f"{VERBO_CURTO[verbo]}: {peso}" if verbo else sem_peso.capitalize(), exercicio]


def ler_config(caminho, ambiente=os.environ):
    """As variáveis de ambiente mandam; no PC, os códigos vêm do .env, criado na primeira vez."""
    definidas = {c: ambiente[c].strip() for c in CHAVES if ambiente.get(c, "").strip()}
    if "PORT" in ambiente:
        # Num servidor o disco é temporário: códigos criados aqui mudavam a cada arranque.
        falta = [c for c in CHAVES if c not in definidas]
        if falta:
            raise SystemExit("Faltam variáveis de ambiente: " + ", ".join(falta))
        curtos = [c for c in CHAVES[:2] if len(definidas[c]) < 16]
        if curtos:
            raise SystemExit("Códigos com menos de 16 caracteres: " + ", ".join(curtos))
        return definidas
    if not caminho.exists():
        caminho.write_text(
            f"CODIGO_PLACA={secrets.token_hex(8)}\n"
            f"TOKEN_APP={secrets.token_hex(16)}\n"
            "GROQ_API_KEY=\n",
            encoding="utf-8",
        )
    linhas = caminho.read_text(encoding="utf-8-sig").splitlines()
    return dict(l.strip().split("=", 1) for l in linhas if "=" in l and not l.startswith("#")) | definidas


def igual(a, b):
    return bool(b) and hmac.compare_digest(a.encode(errors="surrogateescape"), b.encode())


class Ponte:
    def __init__(self, config, armazem, demo=False, transcrever=fala.transcrever, gravacoes=None):
        self.config = config
        self.armazem = armazem
        self.demo = demo
        self._transcrever = transcrever
        self.gravacoes = gravacoes   # pasta onde guardar o som, só se for pedido
        self.http = None
        self.conversas = {}      # id do registo -> Conversa que o criou
        self.leituras = {}       # id do registo -> Future com a leitura da app
        self.app_vista = None    # hora do último pedido da app
        self.recusas = []        # horas dos últimos pedidos com código errado
        self.placa_atual = None  # ligação da placa: só há uma de cada vez
        self.transcricoes = ("", 0)  # dia e quantas já foram feitas

    def aplicacao(self):
        app = web.Application(client_max_size=64 * 1024)
        app.router.add_route("*", "/ota/{codigo}", self.ota)
        app.router.add_route("*", "/ota/{codigo}/", self.ota)
        app.router.add_get("/placa", self.placa)
        app.router.add_get("/saude", self.saude)
        app.router.add_get("/registos", self.listar)
        app.router.add_post("/registos/{id}/leitura", self.leitura)
        app.router.add_post("/registos/{id}/estado", self.estado)
        app.cleanup_ctx.append(self.recursos)
        return app

    async def recursos(self, _app):
        self.http = aiohttp.ClientSession(trust_env=True)
        tarefas = [asyncio.create_task(self.repetir_guardados())]
        if endereco := os.environ.get("RENDER_EXTERNAL_URL"):
            tarefas.append(asyncio.create_task(self.manter_acordada(endereco)))
        yield
        for tarefa in tarefas:
            tarefa.cancel()
        await self.http.close()

    async def saude(self, _pedido):
        """Sem códigos e sem dados: serve para acordar o servidor e ver se está de pé."""
        return web.json_response({"ok": True})

    def recusar(self, erro):
        agora = time.monotonic()
        self.recusas = [t for t in self.recusas if agora - t < 60]
        if len(self.recusas) >= MAX_RECUSAS:
            return web.HTTPTooManyRequests()
        self.recusas.append(agora)
        return erro

    async def transcrever(self, wav):
        hoje = time.strftime("%Y-%m-%d")
        feitas = self.transcricoes[1] if self.transcricoes[0] == hoje else 0
        if feitas >= MAX_TRANSCRICOES:
            raise fala.SemTranscricao("limite diário da ponte")
        texto = await self._transcrever(self.http, wav, self.config.get("GROQ_API_KEY", ""))
        self.transcricoes = (hoje, feitas + 1)
        return texto

    def gravar(self, id_, wav):
        if self.gravacoes:
            nome = f"{time.strftime('%Y%m%d-%H%M%S')}-{id_[:8]}.wav"
            (self.gravacoes / nome).write_bytes(wav)

    async def repetir_guardados(self):
        """Quando a internet volta, transcreve a voz que ficou guardada."""
        while True:
            await asyncio.sleep(REPETIR_S)
            for r in self.armazem.listar("por_transcrever"):
                try:
                    texto = await self.transcrever(r["audio"])
                except fala.SemTranscricao:
                    break
                if texto:
                    self.armazem.transcrito(r["id"], texto)
                else:
                    self.armazem.fechar(r["id"], "rejeitado")
                log.info("recuperado %s: %s", r["id"][:8], texto or "(sem fala)")

    async def manter_acordada(self, endereco):
        """Enquanto houver registos à espera, chama-se a si própria pelo endereço público."""
        while True:
            await asyncio.sleep(ACORDAR_S)
            desde = (time.time() - ACORDAR_MAX_H * 3600) * 1000
            espera = self.armazem.listar("pendente") + self.armazem.listar("por_transcrever")
            if any(r["criado_em"] > desde for r in espera):
                try:
                    async with self.http.get(endereco.rstrip("/") + "/saude", timeout=aiohttp.ClientTimeout(total=30)):
                        pass
                except (aiohttp.ClientError, TimeoutError) as erro:
                    log.warning("não consegui manter-me acordada: %s", type(erro).__name__)

    # ---------- placa ----------

    async def ota(self, pedido):
        """A placa pergunta aqui, ao arrancar, a que servidor se deve ligar."""
        if not igual(pedido.match_info["codigo"], self.config["CODIGO_PLACA"]):
            raise self.recusar(web.HTTPNotFound())
        # Num servidor, quem trata do TLS é o balanceador, que diz aqui se o pedido veio por https.
        seguro = pedido.headers.get("X-Forwarded-Proto", "").split(",")[0].strip() == "https"
        return web.json_response({
            "websocket": {
                "url": f"{'wss' if seguro else 'ws'}://{pedido.host}/placa",
                "token": self.config["CODIGO_PLACA"],
                "version": 1,
            },
            "server_time": {
                "timestamp": int(time.time() * 1000),
                "timezone_offset": time.localtime().tm_gmtoff // 60,
            },
        })

    async def placa(self, pedido):
        if not igual(pedido.headers.get("Authorization", ""), f"Bearer {self.config['CODIGO_PLACA']}"):
            raise self.recusar(web.HTTPUnauthorized())
        ws = web.WebSocketResponse(max_msg_size=64 * 1024)
        await ws.prepare(pedido)
        # A ligação nova ganha: se o Wi-Fi caiu, a antiga pode ter ficado aberta sem ninguém.
        anterior, self.placa_atual = self.placa_atual, ws
        fecho = asyncio.create_task(anterior.close()) if anterior else None
        try:
            await Conversa(self, ws).correr()
        finally:
            if self.placa_atual is ws:
                self.placa_atual = None
            if fecho:
                await fecho
        return ws

    # ---------- app ----------

    def exigir_app(self, pedido):
        if not igual(pedido.headers.get("Authorization", ""), f"Bearer {self.config['TOKEN_APP']}"):
            raise self.recusar(web.HTTPUnauthorized())
        self.app_vista = time.monotonic()

    def app_viva(self):
        return self.app_vista is not None and time.monotonic() - self.app_vista < APP_VIVA_S

    def registo(self, pedido):
        r = self.armazem.obter(pedido.match_info["id"])
        if r is None:
            raise web.HTTPNotFound()
        return r

    async def corpo(self, pedido):
        try:
            dados = await pedido.json()
        except json.JSONDecodeError:
            raise web.HTTPBadRequest()
        if not isinstance(dados, dict):
            raise web.HTTPBadRequest()
        return dados

    async def listar(self, pedido):
        self.exigir_app(pedido)
        return web.json_response([
            {"id": r["id"], "texto": r["texto"], "criadoEm": r["criado_em"]}
            for r in self.armazem.listar("pendente")
        ])

    async def leitura(self, pedido):
        """A app diz o que percebeu do texto, para aparecer na placa."""
        self.exigir_app(pedido)
        r, dados = self.registo(pedido), await self.corpo(pedido)
        espera = self.leituras.get(r["id"])
        if espera and not espera.done():
            espera.set_result((str(dados.get("resumo", ""))[:200], bool(dados.get("completo"))))
        return web.json_response({"ok": True})

    async def estado(self, pedido):
        """A app confirma ou rejeita. Pode repetir o pedido sem efeitos a dobrar."""
        self.exigir_app(pedido)
        r, dados = self.registo(pedido), await self.corpo(pedido)
        novo = dados.get("estado")
        if novo not in ("confirmado", "rejeitado"):
            raise web.HTTPBadRequest()
        if not self.armazem.fechar(r["id"], novo):
            raise web.HTTPConflict()
        conversa = self.conversas.pop(r["id"], None)
        if conversa:
            texto = str(dados.get("mensagem", ""))[:200]
            # "laughing" só aparece aqui: é a festa de um registo confirmado.
            conversa.avisar("laughing" if novo == "confirmado" else "neutral",
                            texto or ("Registado!" if novo == "confirmado" else "Descartado."))
        return web.json_response({"ok": True})


class Conversa:
    """Uma ligação da placa, desde o toque no BOOT até fechar."""

    def __init__(self, ponte, ws):
        self.ponte = ponte
        self.ws = ws
        self.sessao = str(uuid.uuid4())
        self.frases = asyncio.Queue()
        self.ocupada = False       # enquanto responde, não fecha por falta de fala
        self.ultima_fala = time.monotonic()

    async def enviar(self, **dados):
        if not self.ws.closed:
            await self.ws.send_json({"session_id": self.sessao, **dados}, dumps=lambda d: json.dumps(d, ensure_ascii=False))

    async def mostrar(self, emocao, texto):
        """Põe a placa em modo 'a falar', sem som, só com os olhos e a legenda."""
        log.info("na placa: %s", texto)
        await self.enviar(type="tts", state="start")
        await self.enviar(type="llm", emotion=emocao)
        await self.enviar(type="tts", state="sentence_start", text=texto)
        await asyncio.sleep(LER_S)
        await self.enviar(type="tts", state="stop")

    def avisar(self, emocao, texto):
        self.frases.put_nowait(("aviso", (emocao, texto)))

    async def correr(self):
        tarefa = asyncio.create_task(self.responder())
        detetor, descodificador = fala.DetetorDeFrase(), None
        ultimo_pacote = time.monotonic()
        log.info("conversa aberta")
        try:
            while True:
                try:
                    msg = await self.ws.receive(timeout=0.5)
                except TimeoutError:
                    msg = None
                agora = time.monotonic()
                if not self.ocupada and agora - self.ultima_fala > SEM_FALA_S:
                    break
                if msg is None:
                    self.juntar_frase(detetor, detetor.sem_pacotes(agora - ultimo_pacote))
                elif msg.type == aiohttp.WSMsgType.BINARY:
                    descodificador = descodificador or fala.Descodificador()
                    try:
                        pcm = descodificador.pcm(msg.data)
                    except Exception as erro:      # um pacote estragado não derruba a conversa
                        log.warning("pacote ignorado: %s", type(erro).__name__)
                        continue
                    # Continua a ouvir enquanto responde: a placa não faz som, por isso não há eco.
                    self.juntar_frase(detetor, detetor.sem_pacotes(agora - ultimo_pacote))
                    ultimo_pacote = agora
                    if pcm:
                        self.juntar_frase(detetor, detetor.juntar(pcm))
                    if detetor.falado:
                        self.ultima_fala = agora
                elif msg.type == aiohttp.WSMsgType.TEXT:
                    await self.json(msg.data)
                else:
                    break
        finally:
            tarefa.cancel()
            for id_ in [i for i, c in self.ponte.conversas.items() if c is self]:
                del self.ponte.conversas[id_]
            # Fechou a meio: a frase por acabar e as que estavam na fila não se perdem.
            self.juntar_frase(detetor, detetor.terminar("conversa fechada"))
            while not self.frases.empty():
                tipo, valor = self.frases.get_nowait()
                if tipo == "som":
                    self.ponte.armazem.criar(audio=valor)
            await self.ws.close()
            log.info("conversa fechada")

    def juntar_frase(self, detetor, frase):
        if detetor.nota:
            log.info("frase: %s", detetor.nota)
            detetor.nota = ""
        if frase:
            self.ocupada = True
            self.frases.put_nowait(("som", fala.para_wav(fala.reforcar(frase))))

    async def json(self, cru):
        try:
            dados = json.loads(cru)
        except json.JSONDecodeError:
            return
        if not isinstance(dados, dict):
            return
        if dados.get("type") == "hello":
            await self.enviar(type="hello", transport="websocket", audio_params={
                "format": "opus", "sample_rate": 24000, "channels": 1, "frame_duration": 60})
        elif dados.get("type") == "demo" and self.ponte.demo:
            self.ocupada = True
            self.frases.put_nowait(("texto", str(dados.get("texto", ""))[:500]))

    async def responder(self):
        while True:
            tipo, valor = await self.frases.get()
            self.ocupada = True
            try:
                if tipo == "aviso":
                    await self.mostrar(*valor)
                else:
                    await self.tratar_frase(tipo, valor)
            except ConnectionResetError:
                log.info("a placa desligou-se durante a resposta")
            except Exception:
                log.exception("erro ao tratar a frase")
            finally:
                self.ocupada = not self.frases.empty()
                self.ultima_fala = time.monotonic()

    async def tratar_frase(self, tipo, valor):
        armazem = self.ponte.armazem
        if tipo == "som":
            await self.enviar(type="llm", emotion="thinking")
            # Guarda primeiro e transcreve depois: se algo falhar a meio, a voz está salva.
            id_ = armazem.criar(audio=valor)
            self.ponte.gravar(id_, valor)
            inicio = time.monotonic()
            try:
                texto = await self.ponte.transcrever(valor)
            except fala.SemTranscricao as erro:
                log.warning("sem transcrição (%s): voz guardada %s", erro, id_[:8])
                return await self.mostrar("sad", "Não consegui transcrever. Guardei a tua voz.")
            log.info("%.1fs %s: %s", time.monotonic() - inicio, id_[:8], texto or "(sem fala)")
            if not texto:
                armazem.fechar(id_, "rejeitado")
                return await self.mostrar("crying", "Não percebi. Repete, por favor.")
            espera = self.ponte.leituras[id_] = asyncio.get_running_loop().create_future()
            armazem.transcrito(id_, texto)
        else:
            texto = valor
            if not fala.serve_para_a_app(texto):
                log.info("REJEITADO (sem números nem pergunta): %s", texto)
                return await self.mostrar("crying", "Não percebi. Repete, por favor.")
            id_ = armazem.criar(texto=texto)
            espera = self.ponte.leituras[id_] = asyncio.get_running_loop().create_future()
        self.ponte.conversas[id_] = self
        await self.enviar(type="stt", text=texto)
        try:
            resumo, completo = await asyncio.wait_for(espera, ESPERA_APP_S if self.ponte.app_viva() else 0)
        except TimeoutError:
            return await self.mostrar("neutral", "Guardado. Abre a app para confirmar.")
        finally:
            del self.ponte.leituras[id_]
        for parte in para_a_placa(resumo):
            await self.mostrar("happy" if completo else "thinking", parte)


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--porta", type=int, default=int(os.environ.get("PORT", 8000)))
    p.add_argument("--demo", action="store_true", help="aceita texto do simulador, sem Groq")
    p.add_argument("--guardar-som", metavar="PASTA", type=pathlib.Path,
                   help="guarda um WAV de cada frase nesta pasta, fora do repositório")
    args = p.parse_args()
    if args.guardar_som:
        args.guardar_som = args.guardar_som.resolve()
        if args.guardar_som.is_relative_to(PASTA.resolve().parent):
            p.error("a pasta do som tem de ficar fora do repositório")
        args.guardar_som.mkdir(parents=True, exist_ok=True)
    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(message)s")
    logging.getLogger("aiohttp.access").setLevel(logging.WARNING)
    if args.guardar_som:
        log.warning("ATENÇÃO: a voz de cada frase fica gravada em %s", args.guardar_som)
    config = ler_config(PASTA / ".env")
    if not args.demo and not config.get("GROQ_API_KEY"):
        log.warning("Falta a GROQ_API_KEY no ficheiro .env: a voz fica guardada, mas não é transcrita.")
    (PASTA / "dados").mkdir(exist_ok=True)
    armazem = Armazem(PASTA / "dados" / ("demo.db" if args.demo else "ponte.db"))
    log.info("Ponte na porta %s. Os códigos estão %s", args.porta,
             "nas variáveis de ambiente" if "PORT" in os.environ else f"em {PASTA / '.env'}")
    web.run_app(Ponte(config, armazem, args.demo, gravacoes=args.guardar_som).aplicacao(), port=args.porta, print=None,
                access_log=None)     # o endereço OTA leva o código da placa: nunca pode ir para os registos


if __name__ == "__main__":
    main()
