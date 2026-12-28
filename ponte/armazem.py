"""Guarda os registos em SQLite, para nada se perder se a app ou a internet falharem.

Estados: por_transcrever -> pendente -> confirmado | rejeitado
"""
import sqlite3
import time
import uuid


class Armazem:
    def __init__(self, caminho):
        self.bd = sqlite3.connect(caminho)
        self.bd.row_factory = sqlite3.Row
        self.bd.execute(
            """CREATE TABLE IF NOT EXISTS registos (
                 id TEXT PRIMARY KEY,
                 criado_em INTEGER NOT NULL,
                 estado TEXT NOT NULL,
                 texto TEXT,
                 audio BLOB)"""
        )
        self.bd.commit()

    def criar(self, texto=None, audio=None):
        """O id nasce aqui e acompanha o registo até ao Room: é ele que evita duplicados."""
        id_ = str(uuid.uuid4())
        estado = "pendente" if texto else "por_transcrever"
        with self.bd:
            self.bd.execute(
                "INSERT INTO registos VALUES (?, ?, ?, ?, ?)",
                (id_, int(time.time() * 1000), estado, texto, audio),
            )
        return id_

    def obter(self, id_):
        return self.bd.execute("SELECT * FROM registos WHERE id = ?", (id_,)).fetchone()

    def listar(self, estado):
        return self.bd.execute(
            "SELECT * FROM registos WHERE estado = ? ORDER BY criado_em", (estado,)
        ).fetchall()

    def transcrito(self, id_, texto):
        """Já há texto: o áudio deixa de ser preciso e é apagado."""
        with self.bd:
            self.bd.execute(
                "UPDATE registos SET estado = 'pendente', texto = ?, audio = NULL "
                "WHERE id = ? AND estado = 'por_transcrever'",
                (texto, id_),
            )

    def fechar(self, id_, estado):
        """Devolve False se já estava fechado com outro estado. Repetir o mesmo é aceite."""
        with self.bd:
            self.bd.execute(
                "UPDATE registos SET estado = ?, audio = NULL "
                "WHERE id = ? AND estado IN ('pendente', 'por_transcrever')",
                (estado, id_),
            )
        return self.obter(id_)["estado"] == estado
