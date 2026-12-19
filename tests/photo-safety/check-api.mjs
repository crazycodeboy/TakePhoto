// Usage: node tests/photo-safety/check-api.mjs published.aar candidate.aar
// Compare Java declarations AND JVM descriptors. This cannot verify callback behavior.
import {execFileSync} from 'node:child_process';
import {mkdtempSync, readFileSync, rmSync} from 'node:fs';
import {tmpdir} from 'node:os';
import {join, resolve} from 'node:path';

const [before, after] = process.argv.slice(2);
if (!before || !after) throw Error('Pass two AAR files, oldest first');
const tool = name => process.env.JAVA_HOME
    ? join(process.env.JAVA_HOME, 'bin', name + (process.platform === 'win32' ? '.exe' : '')) : name;

function inspect(file) {
    const cwd = mkdtempSync(join(tmpdir(), 'takephoto-api-'));
    const run = (cmd, ...args) => execFileSync(tool(cmd), args, {cwd, encoding:'utf8', windowsHide:true});
    try {
        run('jar', 'xf', resolve(file), 'classes.jar', 'R.txt');
        const names = run('jar', 'tf', 'classes.jar').split(/\r?\n/)
            .filter(s => s.endsWith('.class') && !/\$\d/.test(s))
            .map(s => s.slice(0, -6).replaceAll('/', '.'));
        const dump = run('javap', '-protected', '-constants', '-s', '-classpath', 'classes.jar', ...names);
        const classes = new Set(), api = new Set();
        let owner, declaration;
        for (const line of dump.split(/\r?\n/)) {
            if (line.endsWith('{')) {
                owner = /^(public|protected) /.test(line) ? line.slice(0, -2) : null;
                if (owner) classes.add(owner);
            } else if (owner && /^  (public|protected) /.test(line)) {
                declaration = line.trim();
            } else if (owner && line.trim().startsWith('descriptor:')) {
                api.add(owner + ' :: ' + declaration + ' ' + line.trim());
            } else if (line === '}') owner = null;
        }
        if (!classes.size || !api.size) throw Error('No exported classes or members');
        const resources = new Set(readFileSync(join(cwd, 'R.txt'), 'utf8').split(/\r?\n/).filter(Boolean)
            .map(line => line.split(/\s+/).slice(0, 3).join(' ')));
        return {classes, api, resources};
    } finally {
        rmSync(cwd, {recursive:true, force:true});
    }
}

const old = inspect(before), current = inspect(after);
for (const section of Object.keys(old)) {
    const missing = [...old[section]].filter(x => !current[section].has(x));
    const added = [...current[section]].filter(x => !old[section].has(x));
    console.log(section, old[section].size, '->', current[section].size, 'removed', missing.length, 'added', added.length);
    for (const line of missing) console.log('-', line);
    for (const line of added) console.log('+', line);
    if (missing.length) process.exitCode = 1;
}
