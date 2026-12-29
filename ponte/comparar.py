"""Passa as mesmas gravações por três vocabulários, para ver qual deles inventa menos.

  python comparar.py PASTA

A: o vocabulário antigo, com uma frase de exemplo; B: só nomes de exercícios; C: nenhum.
Na primeira vez cria PASTA/esperado.csv. Preenche-o com o que foi mesmo dito: um campo vazio quer
dizer "não foi dito", e uma linha toda vazia é um som sem fala. Depois corre outra vez.
"""
import argparse
import asyncio
import csv
import pathlib
import re
import time
import unicodedata

import aiohttp

import fala
from ponte import PASTA, ler_config

VOCABULARIOS = {
    "A": "Registo de treino no ginásio: leg press, curl martelo, curl hammer, supino com barra, "
         "agachamento, peso morto, puxada à frente, remada sentada, elevações laterais, "
         "extensão de tríceps. 3 séries de 12 repetições com 22,5 quilos, foi fácil, bom, difícil.",
    "B": fala.VOCABULARIO,
    "C": "",
}
CAMPOS = ["exercicio", "series", "repeticoes", "peso", "sensacao"]
NUMEROS = ["series", "repeticoes", "peso"]
ESPERA_LIMITE_S = 20       # quando a Groq responde 429
ENTRE_PEDIDOS_S = 3.1      # a Groq limita os pedidos por minuto e a 100 por dia (plano gratuito)

UNIDADES = {p: i for i, p in enumerate(
    "zero um dois tres quatro cinco seis sete oito nove dez onze doze treze catorze quinze "
    "dezasseis dezassete dezoito dezanove".split())} | {"uma": 1, "duas": 2}
DEZENAS = {p: 10 * i for i, p in enumerate(
    "vinte trinta quarenta cinquenta sessenta setenta oitenta noventa cem".split(), start=2)}


def palavras(texto):
    """Minúsculas, sem acentos nem plurais e com os números por extenso (até 100) em algarismos."""
    plano = "".join(c for c in unicodedata.normalize("NFD", texto.lower()) if not unicodedata.combining(c))
    saida = []
    for t in re.findall(r"\d+(?:[.,]\d+)?|[a-z]+", plano):
        if t in UNIDADES:
            if saida[-1:] == ["e"] and saida[-2:-1] and saida[-2] in map(str, DEZENAS.values()):
                saida[-2:] = [str(int(saida[-2]) + UNIDADES[t])]
            else:
                saida.append(str(UNIDADES[t]))
        else:
            saida.append(str(DEZENAS[t]) if t in DEZENAS else re.sub(r"(?<=[a-z]{3})s$", "", t).replace(",", "."))
    return saida


def avaliar(dito, texto, campos=CAMPOS):
    """Devolve (campos certos, campos ditos, foi inventado).

    Um campo está certo se aparecer no texto. Não vê em que campo a app o ia pôr.
    """
    obtido = f" {' '.join(palavras(texto))} "
    ditos = [dito[c] for c in campos if dito[c].strip()]
    certos = sum(f" {' '.join(palavras(d))} " in obtido for d in ditos)
    return certos, len(ditos), not ditos and any(c.isalnum() for c in texto)


def ler_esperado(pasta, gravacoes):
    caminho = pasta / "esperado.csv"
    if not caminho.exists():
        with caminho.open("w", encoding="utf-8-sig", newline="") as f:
            escritor = csv.writer(f, delimiter=";")
            escritor.writerow(["ficheiro", *CAMPOS])
            escritor.writerows([g.name, *[""] * len(CAMPOS)] for g in gravacoes)
        return None
    with caminho.open(encoding="utf-8-sig", newline="") as f:
        return {linha["ficheiro"]: linha for linha in csv.DictReader(f, delimiter=";")}


async def pedir_com_espera(http, wav, chave, vocabulario, tentativas=6):
    """O limite de pedidos não pode deitar fora uma comparação a meio."""
    for falta in reversed(range(tentativas)):
        try:
            return await fala.pedir(http, wav, chave, vocabulario=vocabulario)
        except fala.SemTranscricao as erro:
            if "429" not in str(erro) or not falta:
                raise
            await asyncio.sleep(ESPERA_LIMITE_S)


async def comparar(pasta, gravacoes, esperado, chave):
    linhas = []
    async with aiohttp.ClientSession(trust_env=True) as http:
        for g in gravacoes:
            wav = g.read_bytes()
            for nome, vocabulario in VOCABULARIOS.items():
                inicio = time.monotonic()
                dados = await pedir_com_espera(http, wav, chave, vocabulario)
                demora = time.monotonic() - inicio
                texto, m = dados.get("text", "").strip(), fala.medidas(dados)
                certos, ditos, inventado = avaliar(esperado[g.name], texto)
                numeros_certos, numeros_ditos, _ = avaliar(esperado[g.name], texto, NUMEROS)
                linhas.append({
                    "ficheiro": g.name, "vocabulario": nome, "texto": texto, "certos": certos,
                    "ditos": ditos, "numeros_certos": numeros_certos, "numeros_ditos": numeros_ditos,
                    "inventado": int(inventado), "segundos": round(demora, 2),
                    "voz_s": round(fala.segundos_de_voz(wav), 2), **m,
                    "rejeitado": fala.motivo_para_rejeitar(texto, m, fala.segundos_de_voz(wav)) or "",
                })
                await asyncio.sleep(max(0.0, ENTRE_PEDIDOS_S - demora))
    with (pasta / "resultado.csv").open("w", encoding="utf-8-sig", newline="") as f:
        escritor = csv.DictWriter(f, linhas[0].keys(), delimiter=";")
        escritor.writeheader()
        escritor.writerows(linhas)
    return linhas


def mostrar(linhas):
    print("| Vocabulário | Campos certos | Números certos | Frases inventadas | avg_logprob médio | Tempo médio |")
    print("|---|---|---|---|---|---|")
    for nome in VOCABULARIOS:
        ls = [l for l in linhas if l["vocabulario"] == nome]
        confiancas = [l["confianca"] for l in ls if l["confianca"] is not None]
        media = f"{sum(confiancas) / len(confiancas):.2f}" if confiancas else "-"
        print(f"| {nome} | {sum(l['certos'] for l in ls)}/{sum(l['ditos'] for l in ls)} "
              f"| {sum(l['numeros_certos'] for l in ls)}/{sum(l['numeros_ditos'] for l in ls)} "
              f"| {sum(l['inventado'] for l in ls)} | {media} "
              f"| {sum(l['segundos'] for l in ls) / len(ls):.1f} s |")


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("pasta", type=pathlib.Path)
    pasta = p.parse_args().pasta
    gravacoes = sorted(pasta.glob("*.wav"))
    if not gravacoes:
        p.error("não há ficheiros .wav nesta pasta")
    esperado = ler_esperado(pasta, gravacoes)
    if esperado is None:
        return print(f"Criei {pasta / 'esperado.csv'}. Preenche-o e corre outra vez.")
    if faltam := [g.name for g in gravacoes if g.name not in esperado]:
        p.error(f"faltam em esperado.csv: {', '.join(faltam)}")
    chave = ler_config(PASTA / ".env").get("GROQ_API_KEY")
    if not chave:
        p.error("falta a GROQ_API_KEY no .env")
    mostrar(asyncio.run(comparar(pasta, gravacoes, esperado, chave)))


if __name__ == "__main__":
    main()
