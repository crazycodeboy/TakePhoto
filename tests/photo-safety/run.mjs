// Run from a checkout or source archive. Only --compare needs Git history.
import { execFileSync } from 'node:child_process';
import { existsSync, mkdirSync, mkdtempSync, realpathSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { basename, dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { writeFixtures } from './fixtures.mjs';

const here = dirname(fileURLToPath(import.meta.url));
const repo = resolve(here, '../..');
const sourcePath = 'takephoto_library/src/main/java/org/devio/takephoto/';
const original = 'd0141dde21b2e3b5fd1f7e52bfc7330f6d399757'; // v4.1.0
const units = [
    'app/TakePhoto', 'app/TakePhotoImpl', 'compress/CompressConfig', 'compress/CompressImage',
    'compress/CompressImageImpl', 'compress/CompressImageUtil', 'uitl/TConstant', 'uitl/TFileUtils',
    'uitl/TImageFiles', 'uitl/TUriParse', 'uitl/TUtils', 'model/CropOptions', 'model/InvokeParam',
    'model/LubanOptions', 'model/MultipleCrop', 'model/TContextWrap', 'model/TException',
    'model/TExceptionType', 'model/TImage', 'model/TIntentWap', 'model/TResult', 'model/TakePhotoOptions',
];

function run(legacy) {
    const parent = realpathSync(tmpdir());
    const dir = mkdtempSync(join(parent, 'takephoto-jvm-'));
    const exec = (name, args, cwd = dir) =>
        execFileSync(name, args, { cwd, windowsHide: true, timeout: 60000, encoding: 'utf8' });
    try {
        const sources = writeFixtures(dir);
        const names = legacy ? units : [...units, 'uitl/PhotoFiles'];
        for (const name of names) {
            const file = sourcePath + name + '.java';
            if (legacy) {
                const dest = join(dir, file);
                mkdirSync(dirname(dest), {recursive: true});
                writeFileSync(dest, exec('git', ['show', original + ':' + file], repo));
                sources.push(dest);
            } else {
                sources.push(join(repo, file));
            }
        }
        const java = cmd => process.env.JAVA_HOME ? join(process.env.JAVA_HOME, 'bin', cmd) : cmd;
        exec(java('javac'), ['-encoding', 'UTF-8', '-proc:none', '-d', dir,
            ...sources, join(here, 'PhotoSafety.java')]);
        const log = exec(java('java'), ['-Djava.awt.headless=true', '-cp', dir, 'PhotoSafety']);
        const rows = log.trim().split(/\r?\n/).map(line => {
            const [, status, name] = /^(PASS|FAIL) (.+)$/.exec(line) || [];
            if (!name) throw Error('Unexpected test output: ' + line);
            return [name, status];
        });
        if (!rows.length || new Map(rows).size !== rows.length) throw Error('Missing or duplicate checks');
        return new Map(rows);
    } finally {
        if (existsSync(dir) && realpathSync(dir) === dir && dirname(dir) === parent
            && /^takephoto-jvm-[a-zA-Z0-9]{6}$/.test(basename(dir))) {
            rmSync(dir, {recursive: true});
        }
    }
}

try {
    const compare = process.argv.includes('--compare');
    const before = compare ? run(true) : null;
    const after = run(false);
    console.log('Synthetic JPEGs • JVM + ImageIO • Android collaborators replaced');
    console.log((before ? 'v4.1.0   ' : '') + 'Local    Scenario');
    for (const [name, status] of after) {
        if (before && !before.has(name)) throw Error('Missing comparison: ' + name);
        console.log((before ? before.get(name).padEnd(9) : '') + status.padEnd(9) + name);
    }
    const result = rows => [...rows.values()].filter(x => x === 'PASS').length + '/' + rows.size;
    console.log((before ? 'v4.1.0 ' + result(before) + ' -> ' : '') + 'checkout ' + result(after));
    if ([...after.values()].includes('FAIL')) process.exitCode = 1;
} catch (e) {
    console.error(e.message);
    console.error('Requires JDK 17 (java and javac). For --compare use a full clone containing v4.1.0.');
    process.exitCode = 1;
}
