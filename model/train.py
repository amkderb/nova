"""Nova / Novex v1: small transformers trained from scratch on CPU.
Own tokenizer (tokenizer.py), own transformer, own training loop. PyTorch CPU only.

Usage:
  python model/train.py --edition nova --steps 2400 --out model/out
  python model/train.py --edition novex --steps 2400 --out model/out_novex
"""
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
    def forward(self, x, mask):
        B, T, C = x.shape
        h = self.ln1(x)
        q = self.wq(h).view(B, T, self.n_head, self.hd).transpose(1, 2)
        k = self.wk(h).view(B, T, self.n_head, self.hd).transpose(1, 2)
        v = self.wv(h).view(B, T, self.n_head, self.hd).transpose(1, 2)
        att = (q @ k.transpose(-2, -1)) / math.sqrt(self.hd)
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
        mask = torch.triu(torch.ones(T, T, dtype=torch.bool), diagonal=1)
        for b in self.blocks:
            x = b(x, mask)
        x = self.ln_f(x)
        return x @ self.wte.weight.t()

    def export_weights(self):
        parts = [self.wte.weight, self.wpe.weight]
        for b in self.blocks:
            parts += [b.ln1.g, b.wq.weight, b.wk.weight, b.wv.weight, b.wo.weight, b.ln2.g, b.w1.weight, b.w2.weight]
        parts.append(self.ln_f.g)
        buf = bytearray()
        for p in parts:
            buf += p.detach().cpu().numpy().astype("<f4").tobytes()
        return bytes(buf)


def sample(model, tok, prompt, max_new=72, temperature=0.72, top_k=40, top_p=0.92, rep_penalty=1.22, no_repeat_ngram=3):
    """Reference decoder mirroring the TypeScript edge runtime."""
    ctx = model.cfg["ctx"]
    ids = [tok.user_id] + tok.encode(prompt) + [tok.assistant_id]
    out = list(ids)
    gen = []
    for _ in range(max_new):
        x = torch.tensor([out[-ctx:]], dtype=torch.long)
        with torch.no_grad():
            lg = model(x)[0, -1].clone()
        # repetition penalty on recent generated tokens
        for t in set(gen[-64:]):
            lg[t] = lg[t] / rep_penalty if lg[t] > 0 else lg[t] * rep_penalty
        # block repeated n-grams
        if no_repeat_ngram and len(gen) >= no_repeat_ngram - 1:
            prefix = tuple(gen[-(no_repeat_ngram - 1):]) if no_repeat_ngram > 1 else ()
            banned = set()
            for i in range(len(gen) - no_repeat_ngram + 1):
                if tuple(gen[i:i + no_repeat_ngram - 1]) == prefix:
                    banned.add(gen[i + no_repeat_ngram - 1])
            for b in banned:
                lg[b] = -1e9
        probs = F.softmax(lg / temperature, dim=-1)
        topv, topi = torch.topk(probs, min(top_k, probs.numel()))
        topv = topv / topv.sum()
        # top-p
        csum = torch.cumsum(topv, dim=-1)
        keep = csum <= top_p
        keep[0] = True
        topi = topi[keep]; topv = topv[keep]
        topv = topv / topv.sum()
        nxt = int(topi[torch.multinomial(topv, 1)].item())
        if nxt == tok.eos_id or nxt == tok.user_id:
            break
        out.append(nxt)
        gen.append(nxt)
    return tok.decode(gen)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--edition", default="nova", choices=["nova", "novex"])
    ap.add_argument("--corpus", default="")
    ap.add_argument("--out", default="")
    ap.add_argument("--vocab", type=int, default=2048)
    ap.add_argument("--ctx", type=int, default=96)
    ap.add_argument("--d-model", type=int, default=320)
    ap.add_argument("--n-layer", type=int, default=3)
    ap.add_argument("--n-head", type=int, default=4)
    ap.add_argument("--d-ff", type=int, default=768)
    ap.add_argument("--steps", type=int, default=5000)
    ap.add_argument("--batch", type=int, default=8)
    ap.add_argument("--lr", type=float, default=3e-3)
    ap.add_argument("--seed", type=int, default=1337)
    ap.add_argument("--max-minutes", type=float, default=25.0)
    args = ap.parse_args()

    here = os.path.dirname(__file__)
    corpus = args.corpus or os.path.join(here, "corpus.txt" if args.edition == "nova" else "corpus_novex.txt")
    out_dir = args.out or os.path.join(here, "out" if args.edition == "nova" else "out_novex")
    os.makedirs(out_dir, exist_ok=True)
    model_name = "nova-v1" if args.edition == "nova" else "novex-v0"

    random.seed(args.seed); torch.manual_seed(args.seed)
    torch.set_num_threads(max(1, os.cpu_count() or 2))
    text = open(corpus, encoding="utf-8").read()
    docs = [d.strip() for d in text.split(SPECIAL) if d.strip()]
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
    t0 = time.time()
    tok = BPETokenizer.train("\n".join(all_text_lines), vocab_size=args.vocab)
    print(f"[{model_name}] tokenizer vocab {tok.vocab_size} (+specials) trained in {time.time()-t0:.1f}s", flush=True)
    stream = []
    for segs in doc_segments:
        for role, content in segs:
            stream.append(tok.user_id if role == "User" else tok.assistant_id)
            stream += tok.encode(content)
        stream.append(tok.eos_id)
    print(f"[{model_name}] corpus: {len(doc_segments)} docs, {len(stream)} tokens", flush=True)
    vocab_total = tok.vocab_size + 3
    data = torch.tensor(stream, dtype=torch.long)
    ctx = args.ctx
    if len(data) <= ctx + 2:
        raise SystemExit("corpus too small")

    model = NovaGPT(vocab_total, ctx, args.d_model, args.n_layer, args.n_head, args.d_ff)
    nparams = sum(p.numel() for p in model.parameters())
    print(f"[{model_name}] model: {nparams:,} params, d_model={args.d_model} layers={args.n_layer} ctx={ctx}", flush=True)

    model.train()
    opt = torch.optim.AdamW(model.parameters(), lr=args.lr, weight_decay=0.01)
    warm = max(1, args.steps // 10)
    sched = torch.optim.lr_scheduler.LambdaLR(opt, lambda s: min(1.0, (s + 1) / warm) * 0.5 * (1 + math.cos(math.pi * min(1.0, s / args.steps))))
    train_len = int(len(data) * 0.97)
    val_len = len(data) - train_len
    t0 = time.time()
    deadline = t0 + args.max_minutes * 60
    steps_done = 0
    loss_val = 0.0
    for step in range(1, args.steps + 1):
        if time.time() > deadline and step > 20:
            print(f"[{model_name}] time budget reached at step {step-1}/{args.steps}, saving", flush=True)
            break
        idxs = [random.randint(0, max(0, train_len - ctx - 1)) for _ in range(args.batch)]
        x = torch.stack([data[i:i + ctx] for i in idxs])
        y = torch.stack([data[i + 1:i + ctx + 1] for i in idxs])
        logits = model(x)
        loss = F.cross_entropy(logits.view(-1, vocab_total), y.view(-1))
        opt.zero_grad()
        loss.backward()
        torch.nn.utils.clip_grad_norm_(model.parameters(), 1.0)
        opt.step(); sched.step()
        steps_done = step
        loss_val = float(loss.item())
        if step % max(1, args.steps // 12) == 0 or step == 1:
            print(f"[{model_name}] step {step}/{args.steps} loss {loss_val:.3f} lr {sched.get_last_lr()[0]:.4f} elapsed {time.time()-t0:.1f}s", flush=True)

    # held-out loss (last 3% of the stream)
    model.eval()
    val_losses = []
    with torch.no_grad():
        for i in range(0, max(0, val_len - ctx - 1), ctx):
            i0 = train_len + i
            x = data[i0:i0 + ctx][None, :]
            y = data[i0 + 1:i0 + ctx + 1][None, :]
            if y.shape[1] < 2:
                break
            lg = model(x)
            val_losses.append(float(F.cross_entropy(lg.view(-1, vocab_total), y.view(-1)).item()))
    eval_loss = sum(val_losses) / len(val_losses) if val_losses else float("nan")
    print(f"[{model_name}] eval loss {eval_loss:.3f}", flush=True)

    tok.save(os.path.join(out_dir, "tokenizer.json"))
    with open(os.path.join(out_dir, "config.json"), "w") as f:
        json.dump(model.cfg, f, separators=(",", ":"))
    w = model.export_weights()
    cfg_bytes = json.dumps(model.cfg, separators=(",", ":")).encode()
    with open(os.path.join(out_dir, "weights.bin"), "wb") as f:
        f.write(b"NOVA0001")
        f.write(struct.pack("<I", len(cfg_bytes)))
        f.write(cfg_bytes)
        f.write(w)
    print(f"[{model_name}] exported {len(w):,} weight bytes, params {nparams:,}", flush=True)
    with open(os.path.join(out_dir, "model_card.json"), "w") as f:
        json.dump({
            "name": model_name, "edition": args.edition, "config": model.cfg, "params": nparams,
            "steps": steps_done, "batch": args.batch, "corpus_docs": len(doc_segments),
            "corpus_tokens": len(stream), "final_loss": loss_val, "eval_loss": eval_loss,
            "tokenizer": "byte-level BPE, vocab " + str(tok.vocab_size),
        }, f, indent=2)

    prompts = ["hi", "who are you", "what is a variable", "set an alarm for 7:30", "tell me a joke",
               "how do i make a function in python", "what is photosynthesis", "what is 7 + 8"]
    for p in prompts:
        print("PROMPT:", repr(p), flush=True)
        print("  OUT:", repr(sample(model, tok, p)), flush=True)


if __name__ == "__main__":
    main()
