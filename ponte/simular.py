"""Faz de placa, para repetir a demonstração sem o ESP32.

  python simular.py --texto "Leg press, 3 séries de 10 com 80 quilos, foi fácil"   (ponte em --demo)
  python simular.py --wav frase.wav                                                (usa a Groq)
"""
import argparse
import asyncio
import json

import aiohttp
import av

from ponte import PASTA, ler_config


def pacotes_opus(caminho):
    """Lê um ficheiro de som e devolve pacotes Opus de 60 ms, iguais aos da placa."""
    codec = av.CodecContext.create("libopus", "w")
    codec.sample_rate, codec.layout, codec.format = 16000, "mono", "s16"
    codec.options = {"frame_duration": "60"}
    codec.open()
    conversor = av.AudioResampler(format="s16", layout="mono", rate=16000, frame_size=960)
    pacotes = []
    with av.open(str(caminho)) as f:
        for quadro in f.decode(audio=0):
            for parte in conversor.resample(quadro):
                pacotes += [bytes(p) for p in codec.encode(parte)]
    # A placa continua a enviar depois da frase: 3 s de silêncio, para a ponte ver a pausa.
    for _ in range(50):
        vazio = av.AudioFrame(format="s16", layout="mono", samples=960)
        vazio.sample_rate = 16000
        vazio.planes[0].update(bytes(1920))
        pacotes += [bytes(p) for p in codec.encode(vazio)]
    return pacotes


async def conversar(url_ota, texto=None, wav=None, ritmo=0.06, esperar=8.0):
    """Percorre os mesmos passos da placa. Devolve as mensagens que apareceriam no ecrã."""
    recebidas = []
    async with aiohttp.ClientSession() as http:
        async with http.post(url_ota, json={}) as r:
            r.raise_for_status()
            servidor = (await r.json())["websocket"]
        cabecalhos = {"Authorization": f"Bearer {servidor['token']}", "Protocol-Version": "1"}
        async with http.ws_connect(servidor["url"], headers=cabecalhos) as ws:
            await ws.send_json({"type": "hello", "version": 1, "transport": "websocket"})
            await ws.receive_json(timeout=5)
            await ws.send_json({"type": "listen", "state": "start", "mode": "realtime"})
            if texto:
                await ws.send_json({"type": "demo", "texto": texto})
            else:
                for pacote in pacotes_opus(wav):
                    await ws.send_bytes(pacote)
                    await asyncio.sleep(ritmo)
            while True:
                try:
                    msg = await ws.receive(timeout=esperar)
                except TimeoutError:
                    break
                if msg.type != aiohttp.WSMsgType.TEXT:
                    break
                recebidas.append(json.loads(msg.data))
                mostrar(recebidas[-1])
    return recebidas


def mostrar(m):
    if m["type"] == "stt":
        print("TU   :", m["text"])
    elif m["type"] == "llm":
        print("OLHOS:", m["emotion"])
    elif m["type"] == "tts" and "text" in m:
        print("PLACA:", m["text"])


if __name__ == "__main__":
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    grupo = p.add_mutually_exclusive_group(required=True)
    grupo.add_argument("--texto")
    grupo.add_argument("--wav")
    p.add_argument("--porta", type=int, default=8000)
    a = p.parse_args()
    codigo = ler_config(PASTA / ".env")["CODIGO_PLACA"]
    # Espera até 60 s, para dar tempo de confirmar na app e ver a resposta na placa.
    asyncio.run(conversar(f"http://127.0.0.1:{a.porta}/ota/{codigo}", a.texto, a.wav, esperar=60))
