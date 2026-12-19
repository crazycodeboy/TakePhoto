// Run from a checkout or source archive. Only --compare needs Git history.
import { execFileSync } from 'node:child_process';
import { existsSync, mkdirSync, mkdtempSync, readFileSync, realpathSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { basename, dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { writeFixtures } from './fixtures.mjs';

const here = dirname(fileURLToPath(import.meta.url));
const repo = resolve(here, '../..');
const currentPackage = 'org.devio.takephoto';
const baselines = [
    { label: 'v4.0.3', pkg: 'com.jph.takephoto', sha: '1159b02ab65029bb6af1b7adc90279ba79bfa95d' },
    { label: 'v4.1.0', pkg: currentPackage, sha: 'd0141dde21b2e3b5fd1f7e52bfc7330f6d399757' }
];
const units = [
    'app/TakePhoto', 'app/TakePhotoImpl', 'compress/CompressConfig', 'compress/CompressImage',
    'compress/CompressImageImpl', 'compress/CompressImageUtil', 'uitl/TConstant', 'uitl/TFileUtils',
    'uitl/TImageFiles', 'uitl/TUriParse', 'uitl/TUtils', 'model/CropOptions', 'model/InvokeParam',
    'model/LubanOptions', 'model/MultipleCrop', 'model/TContextWrap', 'model/TException',
    'model/TExceptionType', 'model/TImage', 'model/TIntentWap', 'model/TResult', 'model/TakePhotoOptions',
];

function run(baseline) {
    const parent = realpathSync(tmpdir());
    const dir = mkdtempSync(join(parent, 'takephoto-jvm-'));
    const exec = (name, args, cwd = dir) =>
        execFileSync(name, args, { cwd, windowsHide: true, timeout: 60000, encoding: 'utf8' });
    try {
        const pkg = baseline?.pkg ?? currentPackage;
        const sourcePath = 'takephoto_library/src/main/java/' + pkg.replaceAll('.', '/') + '/';
        const sources = writeFixtures(dir, pkg, Boolean(baseline));
        const names = baseline ? units : [...units, 'uitl/PhotoFiles', 'uitl/JpegEnd', 'compress/ImageEncoder'];
        for (const name of names) {
            const file = sourcePath + name + '.java';
            if (baseline) {
                const dest = join(dir, file);
                mkdirSync(dirname(dest), {recursive: true});
                writeFileSync(dest, exec('git', ['show', baseline.sha + ':' + file], repo));
                sources.push(dest);
            } else {
                sources.push(join(repo, file));
            }
        }
        // Only adapt the test imports to the pre-4.1 namespace. Never rewrite library sources.
        if (!baseline) sources.push(join(here, 'JpegEndTest.java'));
        const test = join(dir, 'PhotoSafety.java');
        writeFileSync(test, readFileSync(join(here, 'PhotoSafety.java'), 'utf8').replaceAll(currentPackage, pkg));
        const java = cmd => process.env.JAVA_HOME ? join(process.env.JAVA_HOME, 'bin', cmd) : cmd;
        exec(java('javac'), ['-encoding', 'UTF-8', '-proc:none', '-d', dir, ...sources, test]);
        if (!baseline) {
            console.log(exec(java('java'), ['-Djava.awt.headless=true', '-cp', dir, currentPackage + '.uitl.JpegEndTest']).trim());
        }
        const log = exec(java('java'), ['-Djava.awt.headless=true', '-cp', dir, 'PhotoSafety']);
        const lines = log.trim().split(/\r?\n/);
        const observations = lines.filter(line => line.startsWith('OBS ')).map(line => line.slice(4));
        const rows = lines.filter(line => !line.startsWith('OBS ')).map(line => {
            const [, status, name] = /^(PASS|FAIL) (.+)$/.exec(line) || [];
            if (!name) throw Error('Unexpected test output: ' + line);
            return [name, status];
        });
        if (!rows.length || new Map(rows).size !== rows.length) throw Error('Missing or duplicate checks');
        return { label: baseline?.label ?? 'Local', rows: new Map(rows), observations };
    } finally {
        if (existsSync(dir) && realpathSync(dir) === dir && dirname(dir) === parent
            && /^takephoto-jvm-[a-zA-Z0-9]{6}$/.test(basename(dir))) {
            rmSync(dir, {recursive: true});
        }
    }
}

try {
    const before = process.argv.includes('--compare') ? baselines.map(run) : [];
    const local = run();
    const after = local.rows;
    const columns = [...before, local];
    console.log('Synthetic JPEGs • JVM + ImageIO • Android collaborators replaced');
    console.log('Gallery multi-select after a camera request (fresh = no prior request, keep=false)');
    for (const { label, observations } of columns) {
        for (const line of observations) console.log(label.padEnd(9) + line);
    }
    console.log();
    console.log(columns.map(c => c.label.padEnd(9)).join('') + 'Scenario');
    for (const name of after.keys()) {
        if (before.some(b => !b.rows.has(name) || b.rows.size !== after.size)) {
            throw Error('Mismatched comparison: ' + name);
        }
        console.log(columns.map(c => c.rows.get(name).padEnd(9)).join('') + name);
    }
    const result = rows => [...rows.values()].filter(x => x === 'PASS').length + '/' + rows.size;
    console.log([...before.map(b => b.label + ' ' + result(b.rows)), 'checkout ' + result(after)].join(' -> '));
    if ([...after.values()].includes('FAIL')) process.exitCode = 1;
} catch (e) {
    console.error(e.message);
    console.error('Requires JDK 17 (java and javac). For --compare use a full clone containing v4.0.3 and v4.1.0.');
    process.exitCode = 1;
}
