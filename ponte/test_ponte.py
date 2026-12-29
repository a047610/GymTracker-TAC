import array
import asyncio
import math
import random
import wave

import aiohttp
import pytest
from aiohttp import web
from aiohttp.test_utils import TestServer

import comparar
import fala
import ponte as p
from armazem import Armazem
from simular import conversar

CONFIG = {"CODIGO_PLACA": "codigo-teste", "TOKEN_APP": "token-teste", "GROQ_API_KEY": "x"}
APP = {"Authorization": "Bearer token-teste"}
FRASE = "Leg press, 3 séries de 10 com 80 quilos, foi fácil"


def som(segundos, amplitude, ruido=0):
    rnd = random.Random(1)
    return array.array("h", (
        int(amplitude * math.sin(2 * math.pi * 220 * i / 16000) + rnd.uniform(-ruido, ruido))
        for i in range(int(16000 * segundos))
    )).tobytes()


def partir(pcm):
    return [pcm[i:i + 1920] for i in range(0, len(pcm) - 1919, 1920)]


@pytest.fixture(autouse=True)
def tempos_curtos(monkeypatch):
    monkeypatch.setattr(p, "LER_S", 0.05)
    monkeypatch.setattr(p, "ESPERA_APP_S", 0.5)
    monkeypatch.setattr(p, "REPETIR_S", 0.1)


class Ambiente:
    def __init__(self, tmp_path, transcrever=None, demo=True, gravacoes=None):
        self.bd = Armazem(tmp_path / "t.db")
        self.servidor = TestServer(p.Ponte(CONFIG, self.bd, demo, transcrever or fala.transcrever, gravacoes).aplicacao())

    async def __aenter__(self):
        await self.servidor.start_server()
        self.http = aiohttp.ClientSession(headers=APP)
        self.ota = str(self.servidor.make_url("/ota/codigo-teste"))
        return self

    async def __aexit__(self, *_):
        await self.http.close()
        await self.servidor.close()

    def url(self, caminho):
        return self.servidor.make_url(caminho)

    async def pendentes(self):
        async with self.http.get(self.url("/registos")) as r:
            return await r.json()

    async def enviar(self, caminho, **dados):
        async with self.http.post(self.url(caminho), json=dados) as r:
            return r.status


def textos(msgs):
    return [m["text"] for m in msgs if m["type"] == "tts" and "text" in m]


def olhos(msgs):
    return [m["emotion"] for m in msgs if m["type"] == "llm"]


# ---------- caso normal ----------

def test_frase_chega_a_app_e_a_confirmacao_volta_a_placa(tmp_path):
    async def cenario():
        async with Ambiente(tmp_path) as a:
            placa = asyncio.create_task(conversar(a.ota, FRASE, esperar=1))
            while not (lista := await a.pendentes()):
                await asyncio.sleep(0.01)
            assert lista[0]["texto"] == FRASE
            id_ = lista[0]["id"]
            assert await a.enviar(f"/registos/{id_}/leitura", resumo="Leg Press 3x10 80 kg", completo=True) == 200
            assert await a.enviar(f"/registos/{id_}/estado", estado="confirmado", mensagem="Próximo: 82,5 kg") == 200
            msgs = await placa
            assert textos(msgs) == ["Leg Press 3x10 80 kg", "Próximo: 82,5 kg"]
            assert olhos(msgs) == ["happy", "laughing"]
            assert await a.pendentes() == []
    asyncio.run(cenario())


def test_voz_em_opus_chega_inteira_a_transcricao(tmp_path):
    recebido = []
    pasta = tmp_path / "gravacoes"
    pasta.mkdir()

    async def falso(_http, wav, _chave):
        recebido.append(wav)
        return FRASE

    caminho = tmp_path / "f.wav"
    caminho.write_bytes(fala.para_wav(som(0.5, 0) + som(1.5, 6000)))

    async def cenario():
        async with Ambiente(tmp_path, falso, gravacoes=pasta) as a:
            msgs = await conversar(a.ota, wav=caminho, ritmo=0, esperar=1)
            assert any(m["type"] == "stt" and m["text"] == FRASE for m in msgs)
            assert len(await a.pendentes()) == 1
    asyncio.run(cenario())
    assert len(recebido) == 1
    assert [f.read_bytes() for f in pasta.iterdir()] == recebido      # com --guardar-som
    (tmp_path / "r.wav").write_bytes(recebido[0])
    with wave.open(str(tmp_path / "r.wav")) as w:
        assert 2.0 <= w.getnframes() / w.getframerate() <= 4.6


def test_pergunta_mostra_a_resposta_e_o_motivo_e_nao_fica_pendente(tmp_path):
    async def cenario():
        async with Ambiente(tmp_path) as a:
            placa = asyncio.create_task(conversar(a.ota, "Que peso uso no leg press?", esperar=1))
            while not (lista := await a.pendentes()):
                await asyncio.sleep(0.01)
            id_ = lista[0]["id"]
            await a.enviar(f"/registos/{id_}/leitura", resumo="Leg Press: experimenta 82,5 kg.", completo=True)
            await a.enviar(f"/registos/{id_}/estado", estado="rejeitado", mensagem="Da última vez, 80 kg foi fácil.")
            assert textos(await placa) == ["Sobe: 82,5 kg", "Leg Press", "Da última vez, 80 kg foi fácil."]
            assert await a.pendentes() == []
    asyncio.run(cenario())


def test_o_peso_aparece_primeiro_e_cabe_no_ecra_da_placa():
    casos = {
        "Leg Press: experimenta 87,5 kg.": ["Sobe: 87,5 kg", "Leg Press"],
        "Barbell Bench Press - Medium Grip: mantém 80 kg.": ["Mantém: 80 kg", "Barbell Bench Press - Medium Grip"],
        "Leg Press: desce para 77,5 kg.": ["Desce: 77,5 kg", "Leg Press"],
        "Leg Press: não faças.": ["Não faças", "Leg Press"],
        "Plank: sem sugestão.": ["Sem sugestão", "Plank"],
        "Press: pausa: mantém 80 kg.": ["Mantém: 80 kg", "Press: pausa"],
    }
    for texto, esperado in casos.items():
        assert p.para_a_placa(texto) == esperado
        assert len(esperado[0]) <= 14
    for outro in ("Leg Press, 10 reps, 85 kg, fácil. Confirma na app.", "Não sei qual é o exercício.", ""):
        assert p.para_a_placa(outro) == [outro]


# ---------- falhas ----------

def test_frase_nao_entendida_nao_cria_registo(tmp_path):
    async def vazio(*_):
        return ""

    caminho = tmp_path / "f.wav"
    caminho.write_bytes(fala.para_wav(som(0.5, 0) + som(1, 6000)))

    async def cenario():
        async with Ambiente(tmp_path, vazio) as a:
            msgs = await conversar(a.ota, wav=caminho, ritmo=0, esperar=1)
            assert olhos(msgs)[-1] == "crying"
            assert await a.pendentes() == []
    asyncio.run(cenario())


def test_sem_internet_guarda_a_voz_e_recupera(tmp_path):
    ligada = False

    async def intermitente(*_):
        if not ligada:
            raise fala.SemTranscricao("teste")
        return FRASE

    caminho = tmp_path / "f.wav"
    caminho.write_bytes(fala.para_wav(som(0.5, 0) + som(1, 6000)))

    async def cenario():
        nonlocal ligada
        async with Ambiente(tmp_path, intermitente) as a:
            msgs = await conversar(a.ota, wav=caminho, ritmo=0, esperar=0.5)
            assert olhos(msgs)[-1] == "sad"
            assert await a.pendentes() == []
            ligada = True
            await asyncio.sleep(0.3)
            lista = await a.pendentes()
            assert [r["texto"] for r in lista] == [FRASE]
            assert a.bd.obter(lista[0]["id"])["audio"] is None
    asyncio.run(cenario())


# ---------- recuperação ----------

def test_app_fechada_nao_perde_nem_duplica(tmp_path):
    async def cenario():
        async with Ambiente(tmp_path) as a:
            msgs = await conversar(a.ota, FRASE, esperar=1)
            assert textos(msgs) == ["Guardado. Abre a app para confirmar."]
        # a ponte reinicia com a mesma base de dados
        async with Ambiente(tmp_path) as a:
            primeira, segunda = await a.pendentes(), await a.pendentes()
            assert len(primeira) == 1 and primeira == segunda
            id_ = primeira[0]["id"]
            assert await a.enviar(f"/registos/{id_}/estado", estado="confirmado") == 200
            assert await a.enviar(f"/registos/{id_}/estado", estado="confirmado") == 200   # repetido
            assert await a.enviar(f"/registos/{id_}/estado", estado="rejeitado") == 409
            assert await a.pendentes() == []
    asyncio.run(cenario())


# ---------- segurança ----------

def test_sem_codigos_certos_nao_entra(tmp_path):
    async def cenario():
        async with Ambiente(tmp_path, demo=False) as a, aiohttp.ClientSession() as estranho:
            for metodo, caminho, esperado in [
                ("get", "/ota/errado", 404), ("get", "/placa", 401), ("get", "/registos", 401),
                ("post", "/registos/x/estado", 401), ("post", "/registos/x/leitura", 401),
            ]:
                async with estranho.request(metodo, a.url(caminho)) as r:
                    assert r.status == esperado, caminho
            await conversar(a.ota, FRASE, esperar=0.3)      # fora do modo demo o texto é ignorado
            assert await a.pendentes() == []
    asyncio.run(cenario())


# ---------- ponte online ----------

LONGOS = {"CODIGO_PLACA": "c" * 16, "TOKEN_APP": "t" * 32, "GROQ_API_KEY": "g"}


def test_variaveis_de_ambiente_mandam_sobre_o_env(tmp_path):
    env = tmp_path / ".env"
    local = p.ler_config(env, {})
    assert len(local["CODIGO_PLACA"]) == 16 and len(local["TOKEN_APP"]) == 32
    assert p.ler_config(env, {"GROQ_API_KEY": "nova", "TOKEN_APP": " "}) == {**local, "GROQ_API_KEY": "nova"}


def test_no_servidor_faltar_uma_chave_para_com_erro_e_nao_cria_codigos(tmp_path):
    env = tmp_path / ".env"
    assert p.ler_config(env, {"PORT": "10000", **LONGOS}) == LONGOS
    for chave in LONGOS:
        with pytest.raises(SystemExit, match=chave):
            p.ler_config(env, {"PORT": "10000", **LONGOS, chave: ""})
    with pytest.raises(SystemExit, match="TOKEN_APP") as erro:
        p.ler_config(env, {"PORT": "10000", **LONGOS, "TOKEN_APP": "curto"})
    assert "curto" not in str(erro.value)
    assert not env.exists()


def test_arranque_usa_a_porta_do_servidor_e_nao_regista_enderecos(tmp_path, monkeypatch):
    visto = {}
    monkeypatch.setattr(p, "PASTA", tmp_path)
    monkeypatch.setattr(p.web, "run_app", lambda _app, **opcoes: visto.update(opcoes))
    monkeypatch.setattr("sys.argv", ["ponte.py"])
    for chave, valor in {"PORT": "10000", **LONGOS}.items():
        monkeypatch.setenv(chave, valor)
    p.main()
    assert visto["port"] == 10000 and visto["access_log"] is None


def test_atras_de_https_a_placa_recebe_wss_e_a_saude_nao_mostra_dados(tmp_path):
    async def cenario():
        async with Ambiente(tmp_path) as a, aiohttp.ClientSession() as estranho:
            for proto, esperado in [("https", "wss://"), ("https,http", "wss://"), ("http", "ws://"), (None, "ws://")]:
                async with estranho.post(a.ota, headers={"X-Forwarded-Proto": proto} if proto else {}) as r:
                    assert (await r.json())["websocket"]["url"].startswith(esperado)
            async with estranho.get(a.url("/saude")) as r:
                assert r.status == 200 and await r.json() == {"ok": True}
    asyncio.run(cenario())


def test_codigos_errados_tem_limite_mas_os_certos_passam_sempre(tmp_path, monkeypatch, caplog):
    monkeypatch.setattr(p, "MAX_RECUSAS", 3)

    async def cenario():
        async with Ambiente(tmp_path) as a, aiohttp.ClientSession() as estranho:
            vistos = []
            for caminho in ["/ota/errado", "/placa", "/registos", "/registos", "/ota/errado"]:
                async with estranho.get(a.url(caminho)) as r:
                    vistos.append(r.status)
            assert vistos == [404, 401, 401, 429, 429]
            assert await a.pendentes() == []
            await conversar(a.ota, FRASE, esperar=0.5)
            assert len(await a.pendentes()) == 1
    asyncio.run(cenario())
    assert "codigo-teste" not in "".join(r.getMessage() for r in caplog.records if r.name == "ponte")


def test_codigo_com_letras_estranhas_e_so_um_codigo_errado():
    assert not p.igual("Bearer \udcff\u00e7", "Bearer token-teste")


def test_so_ha_uma_placa_e_a_ligacao_nova_ganha(tmp_path):
    async def cenario():
        placa = {"Authorization": "Bearer codigo-teste"}
        async with Ambiente(tmp_path) as a:
            async with a.http.ws_connect(a.url("/placa"), headers=placa) as antiga:
                async with a.http.ws_connect(a.url("/placa"), headers=placa) as nova:
                    assert (await antiga.receive(timeout=2)).type == aiohttp.WSMsgType.CLOSE
                    await nova.send_json({"type": "hello"})
                    assert (await nova.receive_json(timeout=2))["type"] == "hello"
    asyncio.run(cenario())


def test_teto_diario_guarda_a_voz_e_so_conta_o_que_foi_transcrito(tmp_path, monkeypatch):
    monkeypatch.setattr(p, "MAX_TRANSCRICOES", 1)
    respostas = [fala.SemTranscricao("teste"), FRASE, FRASE, FRASE]

    async def falso(*_):
        r = respostas.pop(0)
        if isinstance(r, Exception):
            raise r
        return r

    async def cenario():
        ponte = p.Ponte(CONFIG, None, transcrever=falso)
        with pytest.raises(fala.SemTranscricao, match="teste"):
            await ponte.transcrever(b"")
        assert await ponte.transcrever(b"") == FRASE
        with pytest.raises(fala.SemTranscricao, match="limite"):
            await ponte.transcrever(b"")
        ponte.transcricoes = ("2000-01-01", 1)      # no dia seguinte recomeça
        assert await ponte.transcrever(b"") == FRASE
    asyncio.run(cenario())


def test_so_se_mantem_acordada_com_registos_recentes_a_espera(tmp_path, monkeypatch):
    monkeypatch.setattr(p, "ACORDAR_S", 0.02)
    visitas = []

    async def saude(pedido):
        visitas.append(pedido.path)
        return web.Response(status=503 if len(visitas) == 1 else 200)      # uma falha não pára o ciclo

    async def houve_visitas():
        await asyncio.sleep(0.05)       # deixa acabar um pedido que já ia a caminho
        visitas.clear()
        await asyncio.sleep(0.3)
        return bool(visitas)

    async def cenario():
        publico = web.Application()
        publico.router.add_get("/saude", saude)
        async with TestServer(publico) as fora:
            monkeypatch.setenv("RENDER_EXTERNAL_URL", str(fora.make_url("/")))
            async with Ambiente(tmp_path, lambda *_: asyncio.sleep(9)) as a:
                assert not await houve_visitas()
                pendente = a.bd.criar(texto=FRASE)
                assert await houve_visitas() and set(visitas) == {"/saude"}
                a.bd.bd.execute("UPDATE registos SET criado_em = criado_em - ?", (13 * 3600 * 1000,))
                assert not await houve_visitas()        # esquecido há mais de 12 horas
                a.bd.criar(audio=b"som")
                assert await houve_visitas()            # voz por transcrever também conta
                a.bd.bd.execute("UPDATE registos SET estado = 'confirmado'")
                assert pendente and not await houve_visitas()
    asyncio.run(cenario())


def test_servidor_que_perdeu_os_dados_arranca_vazio_e_nao_repete_registos(tmp_path):
    async def cenario():
        async with Ambiente(tmp_path) as a:
            await conversar(a.ota, FRASE, esperar=0.5)
            antigo = (await a.pendentes())[0]["id"]
        vazio = tmp_path / "disco-novo"
        vazio.mkdir()
        async with Ambiente(vazio) as a:
            assert await a.pendentes() == []
            # A app trata este 404 como "ponte sem resposta": a série já está gravada no telemóvel.
            assert await a.enviar(f"/registos/{antigo}/estado", estado="confirmado") == 404
            assert await a.enviar(f"/registos/{antigo}/leitura", resumo="x", completo=True) == 404
            await conversar(a.ota, FRASE, esperar=0.5)
            assert (await a.pendentes())[0]["id"] != antigo
    asyncio.run(cenario())


# ---------- fim da frase ----------

def frases(pcm):
    d = fala.DetetorDeFrase()
    return [f for f in map(d.juntar, partir(pcm)) if f]


def test_pausa_curta_nao_parte_a_frase():
    assert len(frases(som(0.5, 0) + som(1, 6000) + som(1.5, 0) + som(1, 6000) + som(3, 0))) == 1


def test_estalido_e_ignorado():
    assert frases(som(1, 0) + som(0.12, 9000) + som(3, 0)) == []


def test_voz_acima_de_ruido_de_fundo_constante():
    assert len(frases(som(6, 0, 700) + som(2, 7000, 700) + som(3, 0, 700))) == 1


def test_com_ruido_forte_a_frase_acaba_no_limite():
    # vozes e máquinas de fundo: o volume nunca pára de variar, por isso não há pausa clara
    confuso = b"".join(som(0.06, a) for a in [600, 5000, 2000, 7000] * 67)
    encontradas = frases(confuso)
    assert len(encontradas) == 1 and len(encontradas[0]) / 32000 <= fala.MAXIMO_S + 0.1


def test_voz_baixa_e_apanhada_e_reforcada():
    encontradas = frases(som(1, 0, 20) + som(2, 300, 20) + som(3, 0, 20))
    assert len(encontradas) == 1
    assert max(array.array("h", fala.reforcar(encontradas[0]))) > 2500


def test_placa_que_deixa_de_enviar_no_silencio_tambem_acaba_a_frase():
    d = fala.DetetorDeFrase()
    assert [f for f in map(d.juntar, partir(som(0.5, 0) + som(1, 6000))) if f] == []
    assert d.sem_pacotes(0.5) is None
    assert d.sem_pacotes(2.1)


def test_duas_frases_seguidas_nao_se_perdem_durante_a_resposta(tmp_path, monkeypatch):
    monkeypatch.setattr(p, "LER_S", 1.0)       # a primeira resposta ainda está no ecrã
    ouvidas = []

    async def falso(*_):
        ouvidas.append(1)
        return f"frase {len(ouvidas)}"

    caminho = tmp_path / "f.wav"
    caminho.write_bytes(fala.para_wav(som(0.5, 0) + som(1, 6000) + som(3, 0) + som(1, 6000)))

    async def cenario():
        async with Ambiente(tmp_path, falso) as a:
            await conversar(a.ota, wav=caminho, ritmo=0, esperar=2)
            assert [r["texto"] for r in await a.pendentes()] == ["frase 1", "frase 2"]
    asyncio.run(cenario())


def test_fechar_a_meio_da_frase_guarda_a_voz(tmp_path):
    from simular import pacotes_opus
    caminho = tmp_path / "f.wav"
    caminho.write_bytes(fala.para_wav(som(0.5, 0) + som(1, 6000)))

    async def cenario():
        async with Ambiente(tmp_path, lambda *_: asyncio.sleep(0, FRASE)) as a:
            async with a.http.ws_connect(a.url("/placa"), headers={"Authorization": "Bearer codigo-teste"}) as ws:
                for pacote in pacotes_opus(caminho)[:25]:
                    await ws.send_bytes(pacote)
            await asyncio.sleep(0.4)
            assert [r["texto"] for r in await a.pendentes()] == [FRASE]
    asyncio.run(cenario())


# ---------- texto inventado ----------

def resposta(texto, sem_fala=0.01, confianca=-0.2, repeticao=1.2):
    return {"text": texto, "segments": [
        {"no_speech_prob": sem_fala, "avg_logprob": confianca, "compression_ratio": repeticao}]}


def transcrever_com(monkeypatch, dados, voz_s):
    async def falso(*_):
        return dados
    monkeypatch.setattr(fala, "pedir", falso)
    return asyncio.run(fala.transcrever(None, fala.para_wav(som(1, 0) + som(voz_s, 6000) + som(2, 0)), "x"))


def test_vocabulario_nao_tem_numeros_nem_sensacoes():
    assert not any(c.isdigit() for c in fala.VOCABULARIO)
    assert not any(p in fala.VOCABULARIO.lower() for p in ["fácil", "difícil", "bom", "quilos", "repetições"])


def test_so_os_casos_claros_sao_rejeitados(monkeypatch):
    assert transcrever_com(monkeypatch, resposta("."), 2) == ""
    assert transcrever_com(monkeypatch, resposta("Obrigado", sem_fala=0.9), 2) == ""
    assert transcrever_com(monkeypatch, resposta("leg " * 40, repeticao=9.0), 2) == ""
    assert transcrever_com(monkeypatch, resposta("É.", confianca=-1.3), 0.4) == ""
    # curta mas com confiança, ou comprida com pouca confiança: fica, e decide o utilizador
    assert transcrever_com(monkeypatch, resposta("8 com 80"), 0.4) == "8 com 80"
    assert transcrever_com(monkeypatch, resposta("8 com 80", confianca=-1.3), 1.5) == "8 com 80"


# Textos que a Groq devolveu nos ensaios de 26/12, sem ninguém ter dito uma série.
SEM_SERIE = ["E aí", "Obrigado.", "Apenas um.", "Apenas um treino de cada sete.", "É.", "Ai, meu Deus.",
             "Não pode falar, não pode falar.", "Leg press."]
# Frases válidas dos ensaios, tal como foram transcritas.
COM_SERIE = [
    "Acabei de fazer curl martelo, 3 séries de 12 com 15 quilos,", "Fiz prensa de pernas, 4 de 12, com 100 quilos.",
    "Elevações laterais, 3 de 15, com 7,5 quilos.", "Oito com oitenta foi difícil.", "8 com 80 foi difícil.",
    "Leg press das repetições com 80 quilos.", "Curl martelo, 12 quilos.", "Agachamentos 4 séries de 8 com 90 kg.",
    "Remada sentada, nove séries com trinta e cinco quilos. Foi fácil.", "Flexões, acabei de fazer 20 repetições, foi fácil.",
    "7 contra 18 foi difícil.", "10 com 27,5 kg.", "mais 6 repetições", "mais seis repetições", "duas séries de dez",
    "vinte e dois quilos e meio", "Supino 80",
    "Que peso uso no leg press?", "Qual é o peso para o supino?", "Quantos quilos ponho na remada?", "Quanto levanto no agachamento?",
]


def test_so_passa_uma_serie_ou_uma_pergunta_de_peso(monkeypatch):
    assert [t for t in SEM_SERIE if fala.serve_para_a_app(t)] == []
    assert [t for t in COM_SERIE if not fala.serve_para_a_app(t)] == []
    assert transcrever_com(monkeypatch, resposta("E aí"), 2) == ""
    assert transcrever_com(monkeypatch, resposta("mais 6 repetições"), 2) == "mais 6 repetições"


def test_texto_sem_serie_nao_cria_registo(tmp_path):
    async def cenario():
        async with Ambiente(tmp_path) as a:
            msgs = await conversar(a.ota, "E aí", esperar=1)
            assert textos(msgs) == ["Não percebi. Repete, por favor."]
            assert await a.pendentes() == []
    asyncio.run(cenario())


def test_pedidos_esgotados_usam_o_modelo_de_reserva(monkeypatch):
    """Servidor falso no lugar da Groq: conta os pedidos e responde 429 aos modelos esgotados."""
    async def cenario(esgotados):
        usados = []

        async def groq(pedido):
            campos = await pedido.post()
            usados.append(campos["model"])
            if campos["model"] in esgotados:
                return web.Response(status=429)
            return web.json_response(resposta("8 com 80"))
        app = web.Application()
        app.router.add_post("/", groq)
        servidor = web.AppRunner(app)
        await servidor.setup()
        sitio = web.TCPSite(servidor, "127.0.0.1", 0)
        await sitio.start()
        porta = sitio._server.sockets[0].getsockname()[1]
        try:
            async with aiohttp.ClientSession() as http:
                wav = fala.para_wav(som(0.5, 0) + som(1, 6000))
                return usados, await fala.transcrever(http, wav, "x", f"http://127.0.0.1:{porta}/")
        except fala.SemTranscricao:
            return usados, None
        finally:
            await servidor.cleanup()
    assert asyncio.run(cenario([])) == ([fala.MODELO], "8 com 80")
    assert asyncio.run(cenario([fala.MODELO])) == ([fala.MODELO, fala.RESERVA], "8 com 80")
    # os dois esgotados: uma tentativa a cada um e a voz fica guardada para mais tarde
    assert asyncio.run(cenario([fala.MODELO, fala.RESERVA])) == ([fala.MODELO, fala.RESERVA], None)


def test_segundos_de_voz_ignora_o_silencio():
    assert 0.9 <= fala.segundos_de_voz(fala.para_wav(som(1, 0, 50) + som(1, 6000, 50) + som(2, 0, 50))) <= 1.2


def test_som_so_e_guardado_se_for_pedido(tmp_path):
    pasta = tmp_path / "gravacoes"
    pasta.mkdir()
    p.Ponte(CONFIG, None).gravar("12345678-a", b"som")
    assert list(pasta.iterdir()) == []
    p.Ponte(CONFIG, None, gravacoes=pasta).gravar("12345678-a", b"som")
    assert [f.read_bytes() for f in pasta.glob("*-12345678.wav")] == [b"som"]


# ---------- comparação de vocabulários ----------

def test_comparar_conta_campos_e_frases_inventadas():
    dito = {"exercicio": "leg press", "series": "", "repeticoes": "10", "peso": "80", "sensacao": "difícil"}
    assert comparar.avaliar(dito, "Leg press, 10 repetições com 80 quilos, foi difícil.") == (4, 4, False)
    assert comparar.avaliar(dito, "Leg press, 10 repetições com 22 quilos.") == (2, 4, False)
    assert comparar.avaliar(dito, "Leg press, dez com oitenta, difícil") == (4, 4, False)
    assert comparar.avaliar(dito, "Leg press, 10 com 22", comparar.NUMEROS) == (1, 2, False)
    nada = dict.fromkeys(comparar.CAMPOS, "")
    assert comparar.avaliar(nada, "Apenas um treino de cada sete.") == (0, 0, True)
    assert comparar.avaliar(nada, "") == (0, 0, False)
    # 22,5 não pode contar como 22 nem como 5
    assert comparar.avaliar({**nada, "peso": "22,5"}, "com 22,5 quilos") == (1, 1, False)
    assert comparar.avaliar({**nada, "peso": "22"}, "com 22,5 quilos") == (0, 1, False)
    # "duas séries" vale 2 e o plural é o mesmo exercício
    assert comparar.avaliar({**nada, "exercicio": "agachamento", "series": "2"}, "Agachamentos, duas séries") == (2, 2, False)


def test_comparar_espera_quando_ha_pedidos_a_mais(monkeypatch):
    respostas = [fala.SemTranscricao("HTTP 429"), {"text": "ok"}]

    async def falso(*_, **__):
        r = respostas.pop(0)
        if isinstance(r, Exception):
            raise r
        return r
    monkeypatch.setattr(fala, "pedir", falso)
    monkeypatch.setattr(comparar, "ESPERA_LIMITE_S", 0)
    assert asyncio.run(comparar.pedir_com_espera(None, b"", "x", "")) == {"text": "ok"}
