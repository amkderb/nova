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
    def train(cls, text, vocab_size=2048, min_freq=2):
        """Word-frequency byte-level BPE: merges are learned inside whitespace chunks
        (" word") weighted by frequency, so training is fast even on large corpora.
        Encoding uses the same merge ranks over raw bytes, which yields the same result
        because no merge ever crosses a chunk boundary."""
        import re
        from collections import Counter
        assert vocab_size > 256
        chunks = re.findall(r" ?[^\s]+", text)
        freq = Counter(chunks)
        words = [[list(c.encode("utf-8")), f] for c, f in freq.items()]
        merges = []
        while 256 + len(merges) < vocab_size:
            counts = Counter()
            for ids, f in words:
                for i in range(len(ids) - 1):
                    counts[(ids[i], ids[i + 1])] += f
            if not counts:
                break
            pair, c = max(counts.items(), key=lambda kv: (kv[1], -kv[0][0], -kv[0][1]))
            if c < min_freq:
                break
            new_id = 256 + len(merges)
            merges.append(pair)
            for w in words:
                ids = w[0]
                out = []
                i = 0
                while i < len(ids):
                    if i < len(ids) - 1 and ids[i] == pair[0] and ids[i + 1] == pair[1]:
                        out.append(new_id)
                        i += 2
                    else:
                        out.append(ids[i])
                        i += 1
                w[0] = out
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
