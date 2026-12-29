import { createHash } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

const offlineShell = {
  name: 'farol-offline-shell',
  enforce: 'post',
  generateBundle(_, bundle) {
    const documentHtml = bundle['index.html'].source.replace('<html ', '<html data-offline ');
    const assets = Object.keys(bundle).filter(file => /^assets\/.+\.(css|js)$/.test(file)).map(file => '/' + file);
    const shell = 'farol-shell-' + createHash('sha256').update(documentHtml).digest('hex').slice(0, 16);
    const worker = readFileSync(new URL('./src/sw.js', import.meta.url), 'utf8');
    this.emitFile({ type: 'asset', fileName: 'sw.js',
      source: `const { shell, documentHtml, assets } = ${JSON.stringify({ shell, documentHtml, assets })};\n${worker}` });
  },
};

export default defineConfig({ plugins: [react(), offlineShell] });
