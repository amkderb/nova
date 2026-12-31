"""Nova byte-level BPE tokenizer. ids 0..255 = raw bytes, merges add ids 256..vocab_size-1,
EOS id = vocab_size. Pure Python, no deps."""
import json

SPECIAL = "<|endoftext|>"

class BPETokenizer:
    """BPE on raw text segments. Special tokens: user=vocab_size, nova=vocab_size+1, eos=vocab_size+2."""
    def __init__(self, merges=None, vocab_size=None, eos_id=None, user_id=None, assistant_id=None):
        self.merges = merges or []  # list of (a, b) ints
        self.vocab_size = vocab_size if vocab_size is not None else 256 + len(self.merges)
        self.user_id = user_id if user_id is not None else self.vocab_size
        self.assistant_id = assistant_id if assistant_id is not None else self.vocab_size + 1
        self.eos_id = eos_id if eos_id is not None else self.vocab_size + 2
        self.ranks = {pair: i for i, pair in enumerate(self.merges)}
        # decode table
        self.table = [bytes([i]) for i in range(256)]
        for i, (a, b) in enumerate(self.merges):
            self.table.append(self.table[a] + self.table[b])

    @classmethod
    def train(cls, text, vocab_size=1024, min_freq=2):
        assert vocab_size > 256
        # work on each line as a chunk (no merges across lines)
        chunks = [list(s.encode("utf-8")) for s in text.split("\n") if s]
        # replace special with its own bytes? Corpus sets EOS separately; remove it here
        merges = []
        while len(merges) < vocab_size - 256:
            counts = {}
            for ch in chunks:
                for i in range(len(ch) - 1):
                    p = (ch[i], ch[i + 1])
                    counts[p] = counts.get(p, 0) + 1
            if not counts:
                break
            best = max(counts.items(), key=lambda kv: (kv[1], -kv[0][0], -kv[0][1]))
            if best[1] < min_freq:
                break
            pair = best[0]
            new_id = 256 + len(merges)
            merges.append(pair)
            new_chunks = []
            for ch in chunks:
                out = []
                i = 0
                while i < len(ch):
                    if i < len(ch) - 1 and ch[i] == pair[0] and ch[i + 1] == pair[1]:
                        out.append(new_id)
                        i += 2
                    else:
                        out.append(ch[i])
                        i += 1
                new_chunks.append(out)
            chunks = new_chunks
        return cls(merges=merges, vocab_size=256 + len(merges))

    def encode(self, text, add_eos=False, max_len=None):
        ids = list(text.encode("utf-8"))
        while len(ids) >= 2:
            best_rank = None
            best_pair = None
            for i in range(len(ids) - 1):
                p = (ids[i], ids[i + 1])
                r = self.ranks.get(p)
                if r is not None and (best_rank is None or r < best_rank):
                    best_rank = r
                    best_pair = p
            if best_pair is None:
                break
            out = []
            i = 0
            new_id = 256 + best_rank
            while i < len(ids):
                if i < len(ids) - 1 and ids[i] == best_pair[0] and ids[i + 1] == best_pair[1]:
                    out.append(new_id)
                    i += 2
                else:
                    out.append(ids[i])
                    i += 1
            ids = out
            if max_len and len(ids) > max_len:
                break
        if add_eos:
            ids.append(self.eos_id)
        return ids

    def decode(self, ids):
        out = bytearray()
        for t in ids:
            if t >= self.vocab_size or t >= len(self.table):
                continue
            out += self.table[t]
        return out.decode("utf-8", errors="ignore")

    def to_json(self):
        return json.dumps({
            "version": 2,
            "vocab_size": self.vocab_size,
            "user_id": self.user_id,
            "assistant_id": self.assistant_id,
            "eos_id": self.eos_id,
            "merges": [list(m) for m in self.merges],
        }, separators=(",", ":"))

    @classmethod
    def from_json(cls, text):
        o = json.loads(text)
        return cls(merges=[tuple(m) for m in o["merges"]], vocab_size=o["vocab_size"], eos_id=o["eos_id"], user_id=o.get("user_id"), assistant_id=o.get("assistant_id"))

    def save(self, path):
        with open(path, "w", encoding="utf-8") as f:
            f.write(self.to_json())

    @classmethod
    def load(cls, path):
        with open(path, encoding="utf-8") as f:
            return cls.from_json(f.read())
