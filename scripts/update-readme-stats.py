#!/usr/bin/env python3
"""
Update auto-generated sections in README.md.

Replaces content between <!-- AUTO-GENERATED: <name> --> and
<!-- /AUTO-GENERATED: <name> --> markers with current repo state.

Trigger files (see .git/hooks/pre-commit):
  adrs/ADR-*.md, business-analysis/stakeholders/SH-*.md,
  requirements/**/*.md, business-objects/*.md, concept/README.md

With --code it also counts the lines of code per language with cloc (run through npx, needs
Node.js and Perl). That takes some seconds, so the hook leaves it out: run it before a pull request.
"""
import glob, json, os, re, subprocess, sys, tempfile
from datetime import date

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
README = os.path.join(ROOT, 'README.md')


def count(pattern):
    return len(glob.glob(os.path.join(ROOT, pattern)))


def concept_version():
    path = os.path.join(ROOT, 'concept', 'README.md')
    try:
        with open(path) as f:
            m = re.search(r'v(\d+\.\d+(?:\.\d+)?)', f.read())
            return f'v{m.group(1)}' if m else '?'
    except FileNotFoundError:
        return '?'


def stakeholder_lines():
    lines = []
    for f in sorted(glob.glob(os.path.join(ROOT, 'business-analysis/stakeholders/SH-*.md'))):
        with open(f) as fh:
            content = fh.read()
        # H1 heading: "# Stakeholder: Name – Role" (or "# Stakeholder Profile: ...") or frontmatter name
        m = re.search(r'^# Stakeholder(?: Profile)?: (.+?)$', content, re.MULTILINE)
        if m:
            raw = m.group(1).strip()
            # Split "Name – Role" → bold name + role
            parts = re.split(r'\s*[–-]\s*', raw, maxsplit=1)
            name = parts[0].strip()
            role = parts[1].strip() if len(parts) > 1 else ''
        else:
            # Frontmatter fallback: "name: Name – Role"
            m2 = re.search(r'^name:\s*(.+?)$', content, re.MULTILINE)
            if m2:
                raw = m2.group(1).strip()
                parts = re.split(r'\s*[–-]\s*', raw, maxsplit=1)
                name = parts[0].strip()
                role = parts[1].strip() if len(parts) > 1 else ''
            else:
                continue
        sh_id = re.search(r'SH-(\d+)', os.path.basename(f)).group(0)
        entry = f'- **{sh_id}** {name}'
        if role:
            entry += f' – {role}'
        lines.append(entry)
    return lines


def adr_rows():
    rows = []
    for f in sorted(glob.glob(os.path.join(ROOT, 'adrs/ADR-*.md'))):
        base = os.path.basename(f)
        if 'template' in base.lower() or base == 'README.md':
            continue
        with open(f) as fh:
            content = fh.read()
        m_title = re.search(r'^# (ADR-\d+: .+?)$', content, re.MULTILINE)
        if not m_title:
            continue
        full_title = m_title.group(1).strip()
        # Shorten: remove "ADR-NNN: " prefix for display
        short = re.sub(r'^ADR-\d+:\s*', '', full_title)
        # Support both frontmatter (status: accepted) and bold (**Status**: accepted)
        m_status = re.search(r'^status:\s*(\w+)', content, re.MULTILINE) or \
                   re.search(r'^\*\*Status\*\*:?\s*(\w+)', content, re.MULTILINE)
        status = m_status.group(1).lower() if m_status else '?'
        adr_id = re.search(r'ADR-\d+', base).group(0)
        rel_path = f'adrs/{base}'
        rows.append(f'| [{adr_id}]({rel_path}) | {short} | {status} |')
    return rows


def build_stats_block():
    n_sh  = count('business-analysis/stakeholders/SH-*.md')
    n_uc  = count('requirements/use-cases/UC-*.md')
    n_req = count('requirements/req/REQ-*.md')
    n_us  = count('requirements/user-stories/US-*.md')
    n_adr = count('adrs/ADR-*.md')   # glob only matches ADR-NNN-*.md
    n_bo  = count('business-objects/*.md')
    ver   = concept_version()
    today = date.today().isoformat()
    return f"""\
| Artifact | Count |
|---|---|
| Stakeholder profiles | {n_sh} |
| Use Cases | {n_uc} |
| Requirements | {n_req} |
| User Stories | {n_us} |
| ADRs | {n_adr} |
| Business Objects | {n_bo} |

_Concept: {ver} · Last update: {today}._"""


def build_stakeholders_block():
    sh_lines = stakeholder_lines()
    n = len(sh_lines)
    header = f'{n} persona profiles have been worked out (see [`business-analysis/stakeholders/`](business-analysis/stakeholders/)):\n'
    return header + '\n' + '\n'.join(sh_lines)


def build_adrs_block():
    rows = adr_rows()
    header = '| ADR | Decision | Status |\n|---|---|---|'
    return header + '\n' + '\n'.join(rows)


BLOCKS = {
    'stats':        build_stats_block,
    'stakeholders': build_stakeholders_block,
    'adrs':         build_adrs_block,
}


CLOC = 'cloc@2.12.0-cloc'

# names of cloc -> names shown; everything else is documentation, data or configuration
LANGUAGES = {
    'Java': 'Java', 'TypeScript': 'TypeScript', 'Vuejs Component': 'Vue', 'Cucumber': 'Gherkin (Cucumber)',
    'Python': 'Python', 'SQL': 'SQL', 'JavaScript': 'JavaScript', 'Bourne Shell': 'Shell',
    'DOS Batch': 'Batch', 'CSS': 'CSS', 'HTML': 'HTML', 'Dockerfile': 'Dockerfile',
}
DOCUMENTATION = {'Markdown', 'PlantUML', 'Text'}

TEST_PATH = re.compile(r'(^|/)src/test/|(^|/)test_[^/]*\.py$|\.(spec|test|stories)\.[a-z]+$|\.feature$')


def is_test(path):
    """Tests, test helpers and stories."""
    return TEST_PATH.search(path) is not None


def count_lines():
    """The files under version control (also new ones that are not ignored), counted by cloc: path -> entry."""
    listed = subprocess.run(['git', 'ls-files', '--cached', '--others', '--exclude-standard'], cwd=ROOT,
                            check=True, capture_output=True, text=True).stdout.splitlines()
    with tempfile.NamedTemporaryFile('w', suffix='.txt') as names:
        names.write('\n'.join(name for name in listed if os.path.isfile(os.path.join(ROOT, name))) + '\n')
        names.flush()
        output = subprocess.run(['npx', '--yes', CLOC, f'--list-file={names.name}', '--by-file', '--json', '--quiet'],
                                cwd=ROOT, check=True, capture_output=True, text=True).stdout
    return {path: entry for path, entry in json.loads(output).items() if path not in ('header', 'SUM')}


def build_code_block():
    rows = {}
    documentation = other = 0
    for path, entry in count_lines().items():
        name = LANGUAGES.get(entry['language'])
        if name is None:
            if entry['language'] in DOCUMENTATION:
                documentation += entry['code']
            else:
                other += entry['code']
            continue
        row = rows.setdefault(name, [0, 0, 0])
        row[0] += 1
        row[2 if is_test(path) else 1] += entry['code']
    ordered = sorted(rows.items(), key=lambda item: (-(item[1][1] + item[1][2]), item[0]))
    lines = ['| Language | Files | Code | Tests and stories | Total |', '|---|---:|---:|---:|---:|']
    for name, (files, code, tests) in ordered:
        lines.append(f'| {name} | {files:,} | {code:,} | {tests:,} | {code + tests:,} |')
    files, code, tests = (sum(row[i] for row in rows.values()) for i in range(3))
    lines.append(f'| **Total** | **{files:,}** | **{code:,}** | **{tests:,}** | **{code + tests:,}** |')
    note = ('_Lines without blank lines and comments, counted with [cloc](https://github.com/AlDanial/cloc). In addition '
            f'{documentation:,} lines of documentation (Markdown, PlantUML) and {other:,} lines of data and '
            'configuration (YAML, JSON, XML, SVG)._')
    return '\n'.join(lines) + '\n\n' + note


def replace_block(content, name, new_body):
    pattern = (
        r'(<!-- AUTO-GENERATED: ' + re.escape(name) + r' -->)'
        r'.*?'
        r'(<!-- /AUTO-GENERATED: ' + re.escape(name) + r' -->)'
    )
    replacement = r'\1\n' + new_body + r'\n\2'
    result, n = re.subn(pattern, replacement, content, flags=re.DOTALL)
    if n == 0:
        print(f'  Warning: marker for "{name}" not found', file=sys.stderr)
    return result


def main():
    with open(README) as f:
        content = f.read()

    original = content
    blocks = dict(BLOCKS)
    failed = False
    if '--code' in sys.argv[1:]:
        blocks['code'] = build_code_block
    for name, builder in blocks.items():
        try:
            new_body = builder()
            content = replace_block(content, name, new_body)
        except Exception as e:
            print(f'  Error in block "{name}": {e}', file=sys.stderr)
            failed = failed or name == 'code'

    if content != original:
        with open(README, 'w') as f:
            f.write(content)
        print('README.md updated.')
    else:
        print('README.md unchanged.')
    return 1 if failed else 0


if __name__ == '__main__':
    sys.exit(main())
