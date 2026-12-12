import { execFileSync } from 'node:child_process';
import { readFileSync, lstatSync } from 'node:fs';

// Exit codes:
//   0 = scan completed and passed
//   1 = scan completed and found problems
//   2 = scan could not run (git unavailable, not a repository, or no tracked files)
let paths;
try {
  paths = execFileSync('git', ['ls-files', '-z'], { encoding: 'utf8' }).split('\0').filter(Boolean);
} catch {
  console.log('INCOMPLETE: git is unavailable or this directory is not a git repository; the source-boundary scan was not performed.');
  process.exit(2);
}
if (paths.length === 0) {
  console.log('INCOMPLETE: git reported no tracked files; the scan range is empty, so the source-boundary scan was not performed.');
  process.exit(2);
}

const blockedPaths = /(?:^|\/)(?:\.env(?=$|\.(?!example$)).*|private-backup|\.codex_tmp|node_modules|uploads(?:-demo|-local)?|deliverables)(?:\/|$)|\.(?:key|pem|p12|pfx|jks|keystore|apk)$/i;
const internalNotes = new RegExp("^(?:AGENTS\\.md$|agent[^/]+/|evals/reports/|scripts/d10-budget-relay\\.mjs$|docs/(?:project-|team-|[^/]*handoff|practice-api-changes-for-workbuddy|practice-consistency-verification|frontend-acceptance|demo-script|showcase-evidence|release-conclusion|release-draft|unified-configuration-verification|updates-))", 'i');
const textFiles = /\.(?:env\.example|yml|yaml|sh|ps1|toml|properties|json|xml|java|js|mjs|vue|md)$/i;
const privateMaterial = /-----BEGIN (?:[A-Z0-9]+ )*PRIVATE KEY-----|\bsk-[a-z0-9]{24,}\b/i;
const cloudAccessKey = /\bLTAI[A-Za-z0-9]{10,}\b/;

const errors = [];
for (const path of paths) {
  if (blockedPaths.test(path) || internalNotes.test(path)) {
    errors.push(`${path} is outside the release source boundary`);
  } else if (textFiles.test(path) && lstatSync(path).isFile()) {
    const content = readFileSync(path, 'utf8');
    if (privateMaterial.test(content) || cloudAccessKey.test(content)) {
      errors.push(`${path} contains a private key marker, a provider credential pattern, or a cloud access key`);
    }
  }
}
if (errors.length) {
  for (const error of errors) console.log(error);
  process.exit(1);
}
