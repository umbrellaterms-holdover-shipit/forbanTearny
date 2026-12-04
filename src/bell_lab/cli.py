"""Three noninteractive commands for a local bell laboratory."""
import argparse
from pathlib import Path
from .config import load_bank
from .generator import generate_file
from .synthesis import synthesize
from .audio import export_wav, preview


def main(argv=None):
    parser = argparse.ArgumentParser(description='Bell Lab: invent and render modal bells.')
    commands = parser.add_subparsers(dest='command', required=True)
    render = commands.add_parser('render', help='Render a bank or directory of YAML banks')
    render.add_argument('source', type=Path)
    render.add_argument('--output', type=Path, default=Path('output'), help='Root directory; each bank gets a subdirectory')
    generate = commands.add_parser('generate', help='Generate persistent editable YAML definitions')
    generate.add_argument('recipe', type=Path)
    generate.add_argument('--output', type=Path, required=True)
    play = commands.add_parser('preview', help='Synthesize and play one bell')
    play.add_argument('bank', type=Path)
    play.add_argument('name')
    for command in (render, play):
        command.add_argument('--max-duration', type=float, default=30, help='Maximum seconds per bell (default: 30)')
        command.add_argument('--fade-seconds', type=float, default=1, help='Final fade-out in seconds, within the duration cap (default: 1; positive)')
    args = parser.parse_args(argv)
    try:
        if args.command == 'generate':
            bank = generate_file(args.recipe, args.output)
            print(f"Generated {len(bank['bells'])} definitions: {args.output}")
        elif args.command == 'preview':
            bells = load_bank(args.bank)
            bell = next((b for b in bells if b.name == args.name), None)
            if bell is None:
                raise ValueError(f'{args.bank}: bell {args.name!r} not found')
            preview(synthesize(bell, max_duration=args.max_duration, fade_seconds=args.fade_seconds))
        else:
            sources = sorted(p for p in args.source.iterdir() if p.suffix.lower() in ('.yaml', '.yml')) if args.source.is_dir() else [args.source]
            if not sources:
                raise ValueError(f'{args.source}: no YAML banks found')
            stems = [p.stem.casefold() for p in sources]
            if len(stems) != len(set(stems)):
                raise ValueError('Bank filenames have colliding output directory names')
            for source in sources:
                for bell in load_bank(source):
                    path = args.output / source.stem / f'{bell.name}.wav'
                    export_wav(path, synthesize(bell, max_duration=args.max_duration, fade_seconds=args.fade_seconds))
                    print(path)
    except (ValueError, OSError) as exc:
        parser.exit(2, f'bell-lab: {exc}\n')


if __name__ == '__main__':
    main()
