"""python -m voicegen build <character> [--model kokoro] [--takes 3] [--no-asr] [--only event/slot#variant,...]"""
import argparse
import pathlib

from . import pack, script

CHARACTERS = pathlib.Path(__file__).resolve().parents[1] / "characters"


def main():
    p = argparse.ArgumentParser(prog="voicegen")
    sub = p.add_subparsers(dest="cmd", required=True)
    b = sub.add_parser("build", help="generate a voice pack into app/src/main/assets/voices or packs/voices")
    b.add_argument("character")
    b.add_argument("--model", default="kokoro")
    b.add_argument("--takes", type=int, default=3)
    b.add_argument("--batch-size", type=int, default=1)
    b.add_argument("--units", default="both", choices=["metric", "imperial", "both"])
    b.add_argument("--no-asr", action="store_true")
    b.add_argument("--only", default="", help="comma-separated event/slot#variant keys to regenerate in an existing pack")
    ba = sub.add_parser("build-all", help="load model and QA once, build multiple voice packs in batches")
    ba.add_argument("characters", nargs="+")
    ba.add_argument("--model", default="qwen3")
    ba.add_argument("--takes", type=int, default=3)
    ba.add_argument("--batch-size", type=int, default=8)
    ba.add_argument("--units", default="both", choices=["metric", "imperial", "both"])
    ba.add_argument("--no-asr", action="store_true")
    ba.add_argument("--stats", default="", help="optional JSON path to write QA and timing metrics")
    s = sub.add_parser("script", help="print the expanded script")
    s.add_argument("character")
    d = sub.add_parser("design-ref", help="design original character reference clip(s) with Qwen3-TTS VoiceDesign")
    d.add_argument("characters", nargs="+")
    args = p.parse_args()
    if args.cmd == "design-ref":
        design_refs([CHARACTERS / c for c in args.characters])
        return
    if args.cmd == "build-all":
        stats_path = pathlib.Path(args.stats) if args.stats else None
        pack.build_all(
            [CHARACTERS / c for c in args.characters],
            args.model,
            takes=args.takes,
            units=args.units,
            use_asr=not args.no_asr,
            batch_size=args.batch_size,
            stats_path=stats_path,
        )
        return
    char_dir = CHARACTERS / args.character
    if args.cmd == "build":
        only = {k.strip() for k in args.only.split(",") if k.strip()} or None
        pack.build(char_dir, args.model, args.takes, units=args.units, use_asr=not args.no_asr, only=only,
                   batch_size=args.batch_size)
    else:
        for line in script.expand(script.load_character(char_dir)):
            print(f"{line.key:24} {line.text}")


def design_refs(char_dirs: list[pathlib.Path]) -> None:
    """Uses Qwen3-TTS-12Hz-1.7B-VoiceDesign (Apache-2.0) to create 100% original character reference clips."""
    import soundfile as sf
    import torch
    from qwen_tts import Qwen3TTSModel

    use_cuda = torch.cuda.is_available()
    dtype = torch.bfloat16 if (use_cuda and torch.cuda.is_bf16_supported()) else (torch.float16 if use_cuda else torch.float32)
    print("Loading Qwen/Qwen3-TTS-12Hz-1.7B-VoiceDesign ...", flush=True)
    model = Qwen3TTSModel.from_pretrained(
        "Qwen/Qwen3-TTS-12Hz-1.7B-VoiceDesign",
        device_map="cuda:0" if use_cuda else "cpu",
        dtype=dtype,
        attn_implementation="sdpa",
    )
    base_dir = pathlib.Path(__file__).resolve().parents[1]
    for cdir in char_dirs:
        ch = script.load_character(cdir)
        prompt = ch.get("design_prompt")
        sample = ch.get("design_sample")
        dest_rel = ch.get("voices", {}).get("qwen3")
        if not (prompt and sample and dest_rel):
            raise ValueError(f"{ch['id']}: needs design_prompt, design_sample and voices.qwen3")
        dest = base_dir / dest_rel
        dest.parent.mkdir(parents=True, exist_ok=True)
        torch.manual_seed(42)
        if use_cuda:
            torch.cuda.manual_seed_all(42)
        print(f"Designing original voice for {ch['id']} -> {dest_rel}", flush=True)
        wavs, sr = model.generate_voice_design(text=sample, language="English", instruct=prompt)
        sf.write(str(dest), wavs[0], int(sr))
        dest.with_suffix(".txt").write_text(sample + "\n", encoding="utf-8")
        print(f"  saved {dest.name} ({len(wavs[0]) / sr:.2f}s @ {sr} Hz)", flush=True)


if __name__ == "__main__":
    main()
