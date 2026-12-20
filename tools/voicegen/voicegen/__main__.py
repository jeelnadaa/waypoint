"""python -m voicegen build <character> [--model kokoro] [--takes 3] [--no-asr] [--only event/slot#variant,...]"""
import argparse
import pathlib

from . import pack, script

CHARACTERS = pathlib.Path(__file__).resolve().parents[1] / "characters"


def main():
    p = argparse.ArgumentParser(prog="voicegen")
    sub = p.add_subparsers(dest="cmd", required=True)
    b = sub.add_parser("build", help="generate a voice pack into app/src/main/assets/voices")
    b.add_argument("character")
    b.add_argument("--model", default="kokoro")
    b.add_argument("--takes", type=int, default=3)
    b.add_argument("--units", default="both", choices=["metric", "imperial", "both"])
    b.add_argument("--no-asr", action="store_true")
    b.add_argument("--only", default="", help="comma-separated event/slot#variant keys to regenerate in an existing pack")
    s = sub.add_parser("script", help="print the expanded script")
    s.add_argument("character")
    args = p.parse_args()
    char_dir = CHARACTERS / args.character
    if args.cmd == "build":
        only = {k.strip() for k in args.only.split(",") if k.strip()} or None
        pack.build(char_dir, args.model, args.takes, units=args.units, use_asr=not args.no_asr, only=only)
    else:
        for line in script.expand(script.load_character(char_dir)):
            print(f"{line.key:24} {line.text}")


if __name__ == "__main__":
    main()
