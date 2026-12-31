"""Nova v0: a tiny transformer language model trained from scratch on CPU.
Own tokenizer (tokenizer.py), own transformer, own training loop. PyTorch CPU only."""
import argparse, json, math, os, random, re, struct, sys, time
sys.path.insert(0, os.path.dirname(__file__))
from tokenizer import BPETokenizer, SPECIAL

import torch
import torch.nn as nn
import torch.nn.functional as F

class RMSNorm(nn.Module):
    def __init__(self, d, eps=1e-5):
        super().__init__()
        self.g = nn.Parameter(torch.ones(d))
        self.eps = eps
    def forward(self, x):
        return x * torch.rsqrt(x.pow(2).mean(-1, keepdim=True) + self.eps) * self.g

class Block(nn.Module):
    def __init__(self, d, n_head, d_ff):
        super().__init__()
        self.n_head = n_head
        self.d = d
        self.hd = d // n_head
        self.ln1 = RMSNorm(d)
        self.wq = nn.Linear(d, d, bias=False)
        self.wk = nn.Linear(d, d, bias=False)
        self.wv = nn.Linear(d, d, bias=False)
        self.wo = nn.Linear(d, d, bias=False)
        self.ln2 = RMSNorm(d)
        self.w1 = nn.Linear(d, d_ff, bias=False)
        self.w2 = nn.Linear(d_ff, d, bias=False)
    def forward(self, x):
        B, T, C = x.shape
        h = self.ln1(x)
        q = self.wq(h).view(B, T, self.n_head, self.hd).transpose(1, 2)
        k = self.wk(h).view(B, T, self.n_head, self.hd).transpose(1, 2)
        v = self.wv(h).view(B, T, self.n_head, self.hd).transpose(1, 2)
        att = (q @ k.transpose(-2, -1)) / math.sqrt(self.hd)
        mask = torch.triu(torch.ones(T, T, dtype=torch.bool), diagonal=1)
        att = att.masked_fill(mask, float("-inf"))
        att = F.softmax(att, dim=-1)
        y = (att @ v).transpose(1, 2).contiguous().view(B, T, C)
        x = x + self.wo(y)
        h2 = self.ln2(x)
        x = x + self.w2(F.gelu(self.w1(h2), approximate="tanh"))
        return x

class NovaGPT(nn.Module):
    def __init__(self, vocab_size, ctx, d_model, n_layer, n_head, d_ff):
        super().__init__()
        self.cfg = dict(vocab_size=vocab_size, ctx=ctx, d_model=d_model, n_layer=n_layer, n_head=n_head, d_ff=d_ff)
        self.wte = nn.Embedding(vocab_size, d_model)
        self.wpe = nn.Embedding(ctx, d_model)
        self.blocks = nn.ModuleList([Block(d_model, n_head, d_ff) for _ in range(n_layer)])
        self.ln_f = RMSNorm(d_model)
    def forward(self, idx):
        B, T = idx.shape
        x = self.wte(idx) + self.wpe(torch.arange(T, device=idx.device))[None, :, :]
        for b in self.blocks:
            x = b(x)
        x = self.ln_f(x)
        logits = x @ self.wte.weight.t()
        return logits

    def export_weights(self):
        parts = [self.wte.weight, self.wpe.weight]
        for b in self.blocks:
            parts += [b.ln1.g, b.wq.weight, b.wk.weight, b.wv.weight, b.wo.weight, b.ln2.g, b.w1.weight, b.w2.weight]
        parts.append(self.ln_f.g)
        buf = bytearray()
        for p in parts:
            buf += p.detach().cpu().numpy().astype("<f4").tobytes()
        return bytes(buf)

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--corpus", default=os.path.join(os.path.dirname(__file__), "corpus.txt"))
    ap.add_argument("--out", default=os.path.join(os.path.dirname(__file__), "out"))
    ap.add_argument("--vocab", type=int, default=1024)
    ap.add_argument("--ctx", type=int, default=96)
    ap.add_argument("--d-model", type=int, default=128)
    ap.add_argument("--n-layer", type=int, default=3)
    ap.add_argument("--n-head", type=int, default=4)
    ap.add_argument("--d-ff", type=int, default=384)
    ap.add_argument("--steps", type=int, default=800)
    ap.add_argument("--batch", type=int, default=8)
    ap.add_argument("--lr", type=float, default=3e-3)
    ap.add_argument("--seed", type=int, default=1337)
    ap.add_argument("--resume", default="")
    args = ap.parse_args()

    random.seed(args.seed); torch.manual_seed(args.seed)
    text = open(args.corpus, encoding="utf-8").read()
    tok_path = os.path.join(args.out, "tokenizer.json")
    docs = [d.strip() for d in text.split(SPECIAL) if d.strip()]
    # split each doc into User / Nova segments
    doc_segments = []
    all_text_lines = []
    for d in docs:
        ms = list(re.finditer(r"(?m)^(User|Nova): ", d))
        segs = []
        for i, m in enumerate(ms):
            role = m.group(1)
            start = m.end()
            end = ms[i + 1].start() if i + 1 < len(ms) else len(d)
            content = d[start:end].strip()
            if content:
                segs.append((role, content))
                all_text_lines.append(content.replace("\n", " "))
        if segs:
            doc_segments.append(segs)
    if not os.path.exists(tok_path) or True:
        tok = BPETokenizer.train("\n".join(all_text_lines), vocab_size=args.vocab)
    print(f"tokenizer: vocab {tok.vocab_size}, specials user={tok.user_id} nova={tok.assistant_id} eos={tok.eos_id}")
    docs = doc_segments
    stream = []
    for segs in docs:
        for role, content in segs:
            stream.append(tok.user_id if role == "User" else tok.assistant_id)
            stream += tok.encode(content)
        stream.append(tok.eos_id)
    print(f"corpus: {len(docs)} docs, {len(stream)} tokens")
    vocab_total = tok.vocab_size + 3
    data = torch.tensor(stream, dtype=torch.long)
    ctx = args.ctx
    if len(data) <= ctx + 2:
        raise SystemExit("corpus too small")

    model = NovaGPT(vocab_total, ctx, args.d_model, args.n_layer, args.n_head, args.d_ff)
    nparams = sum(p.numel() for p in model.parameters())
    print(f"model: {nparams:,} params")

    model.train()
    opt = torch.optim.AdamW(model.parameters(), lr=args.lr, weight_decay=0.01)
    sched = torch.optim.lr_scheduler.LambdaLR(opt, lambda s: min(1.0, (s + 1) / max(1, args.steps // 10)) * 0.5 * (1 + math.cos(math.pi * min(1.0, s / args.steps))))
    # held-out sanity slice at end of stream
    train_len = int(len(data) * 0.95)
    t0 = time.time()
    for step in range(1, args.steps + 1):
        idxs = [random.randint(0, train_len - ctx - 1) for _ in range(args.batch)]
        x = torch.stack([data[i:i + ctx] for i in idxs])
        y = torch.stack([data[i + 1:i + ctx + 1] for i in idxs])
        logits = model(x)
        loss = F.cross_entropy(logits.view(-1, vocab_total), y.view(-1))
        opt.zero_grad()
        loss.backward()
        torch.nn.utils.clip_grad_norm_(model.parameters(), 1.0)
        opt.step(); sched.step()
        if step % max(1, args.steps // 10) == 0 or step == 1:
            print(f"step {step}/{args.steps} loss {loss.item():.3f} lr {sched.get_last_lr()[0]:.4f} elapsed {time.time()-t0:.1f}s", flush=True)

    os.makedirs(args.out, exist_ok=True)
    tok.save(os.path.join(args.out, "tokenizer.json"))
    with open(os.path.join(args.out, "config.json"), "w") as f:
        json.dump(model.cfg, f, separators=(",", ":"))
    w = model.export_weights()
    cfg_bytes = json.dumps(model.cfg, separators=(",", ":")).encode()
    with open(os.path.join(args.out, "weights.bin"), "wb") as f:
        f.write(b"NOVA0001")
        f.write(struct.pack("<I", len(cfg_bytes)))
        f.write(cfg_bytes)
        f.write(w)
    print(f"exported: {len(w):,} weight bytes, total weights.bin {8+4+len(cfg_bytes)+len(w):,} bytes, params {nparams:,}")
    with open(os.path.join(args.out, "model_card.json"), "w") as f:
        json.dump({"name": "nova-v0", "config": model.cfg, "params": nparams, "steps": args.steps, "batch": args.batch, "corpus_docs": len(docs), "corpus_tokens": len(stream), "final_loss": float(loss.item())}, f, indent=2)

    # sample generations
    model.eval()
    prompts = ["hi", "who are you", "what is a variable", "set an alarm for 7:30", "tell me a joke"]
    with torch.no_grad():
        for p in prompts:
            ids = [tok.user_id] + tok.encode(p) + [tok.assistant_id]
            out = list(ids)
            for _ in range(64):
                x = torch.tensor([out[-ctx:]], dtype=torch.long)
                lg = model(x)[0, -1] / 0.7
                topv, topi = torch.topk(lg, 40)
                probs = F.softmax(topv, dim=-1)
                nxt = int(topi[torch.multinomial(probs, 1)].item())
                if nxt == tok.eos_id: break
                out.append(nxt)
            print("PROMPT:", repr(p))
            print("  OUT:", repr(tok.decode(out[len(ids):])))
            print("  FULL:", repr(tok.decode(out)))

if __name__ == "__main__":
    main()
