// Quick static checks on a generated artifact before it is shown. Catches the bugs models make most often (cut-off
// files, syntax errors, scripts that look up elements that don't exist) so the model can fix them in the same turn.
// Nothing here runs the code: vm.Script only compiles it.
import vm from 'node:vm';

const SKIP_TYPES = /type\s*=\s*["']?(module|text\/babel|text\/jsx|application\/(ld\+)?json|importmap|text\/template|text\/x-|x-shader)/i;

export function lintArtifact(type, content) {
  const c = String(content || '');
  const issues = [];
  if (type === 'html') {
    if (/<html[\s>]/i.test(c) && !/<\/html>/i.test(c)) issues.push('The file is cut off (no closing </html>). Send the complete file.');
    const opens = (c.match(/<script\b/gi) || []).length, closes = (c.match(/<\/script>/gi) || []).length;
    if (opens !== closes) issues.push(`Unbalanced <script> tags (${opens} opened, ${closes} closed).`);
    for (const m of c.matchAll(/<script\b([^>]*)>([\s\S]*?)<\/script>/gi)) {
      const [, attrs, code] = m;
      if (/\bsrc\s*=/i.test(attrs) || !code.trim() || SKIP_TYPES.test(attrs)) continue;
      try { new vm.Script(code, { filename: 'page.js' }); }
      catch (e) {
        const line = String(e.stack || '').match(/page\.js:(\d+)/)?.[1];
        const text = line ? code.split('\n')[+line - 1]?.trim().slice(0, 120) : '';
        issues.push(`JavaScript syntax error: ${e.message}${text ? ` near \`${text}\`` : ''}.`);
      }
    }
    // Elements the script needs that the page never creates.
    const ids = new Set([...c.matchAll(/\bid\s*=\s*(?:["'`]([^"'`\s$]+)["'`]|([\w-]+))/gi)].map(m => m[1] || m[2]));
    for (const m of c.matchAll(/\.id\s*=\s*["'`]([^"'`$]+)["'`]/g)) ids.add(m[1]);
    for (const m of c.matchAll(/setAttribute\(\s*["']id["']\s*,\s*["'`]([^"'`$]+)["'`]/g)) ids.add(m[1]);
    const missing = new Set();
    for (const m of c.matchAll(/getElementById\(\s*["']([^"']+)["']\s*\)/g)) if (!ids.has(m[1])) missing.add(m[1]);
    for (const m of c.matchAll(/querySelector(?:All)?\(\s*["']#([\w-]+)["']\s*\)/g)) if (!ids.has(m[1])) missing.add(m[1]);
    if (missing.size) issues.push(`The script uses elements that are not in the HTML: ${[...missing].slice(0, 8).map(x => '#' + x).join(', ')}. Add them or fix the ids.`);
    if (/classList\.(add|remove|toggle)\(\s*(['"`])[^'"`]*\s[^'"`]*\2/.test(c)) issues.push('classList.add/remove/toggle take ONE class per argument; "a b" in one string throws. Use classList.add("a", "b") or loop over the classes.');
    if (/\.appendChild\(\s*[\w.$]+\s*,\s*[\w.$]+\s*\)/.test(c)) issues.push('appendChild() takes ONE node, the second one is silently dropped; use el.append(a, b).');
  }
  return issues;
}
