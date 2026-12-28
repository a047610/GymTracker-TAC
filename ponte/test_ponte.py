import array
import asyncio
import math
import random
import wave

import aiohttp
import pytest
from aiohttp.test_utils import TestServer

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
    def __init__(self, tmp_path, transcrever=None, demo=True):
        self.bd = Armazem(tmp_path / "t.db")
        self.servidor = TestServer(p.Ponte(CONFIG, self.bd, demo, transcrever or fala.transcrever).aplicacao())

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
            assert olhos(msgs) == ["happy", "happy"]
            assert await a.pendentes() == []
    asyncio.run(cenario())


def test_voz_em_opus_chega_inteira_a_transcricao(tmp_path):
    recebido = []

    async def falso(_http, wav, _chave):
        recebido.append(wav)
        return FRASE

    caminho = tmp_path / "f.wav"
    caminho.write_bytes(fala.para_wav(som(0.5, 0) + som(1.5, 6000)))

    async def cenario():
        async with Ambiente(tmp_path, falso) as a:
            msgs = await conversar(a.ota, wav=caminho, ritmo=0, esperar=1)
            assert any(m["type"] == "stt" and m["text"] == FRASE for m in msgs)
            assert len(await a.pendentes()) == 1
    asyncio.run(cenario())
    assert len(recebido) == 1
    (tmp_path / "r.wav").write_bytes(recebido[0])
    with wave.open(str(tmp_path / "r.wav")) as w:
        assert 2.0 <= w.getnframes() / w.getframerate() <= 4.6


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
