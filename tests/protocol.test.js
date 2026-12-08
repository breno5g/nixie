// Run with: gjs -m tests/protocol.test.js
import {parseHello, parseLine, parseSnapshot, VERSION} from '../extension/nixie@breno5g/protocol.js';

const eq = (actual, expected, what) => {
    if (JSON.stringify(actual) !== JSON.stringify(expected))
        throw new Error(`${what}: got ${JSON.stringify(actual)}, expected ${JSON.stringify(expected)}`);
};

eq(parseLine('{"type":"x"}'), {type: 'x'}, 'object line');
eq(parseLine('nope'), null, 'not JSON');
eq(parseLine('[1]'), null, 'array');
eq(parseLine('{"a":1}'), null, 'no type');

const token = 'ab'.repeat(32);
const hello = {type: 'hello', v: VERSION, token, device: '  Galaxy S25 Ultra '};
eq(parseHello(hello, token), 'Galaxy S25 Ultra', 'good hello');
eq(parseHello({...hello, token: 'ab'.repeat(31) + 'ac'}, token), null, 'wrong token');
eq(parseHello({...hello, token: 'ab'}, token), null, 'short token');
eq(parseHello({...hello, token: 42}, token), null, 'token not a string');
eq(parseHello({...hello, v: 2}, token), null, 'other version');
eq(parseHello({...hello, device: ''}, token), 'Phone', 'nameless phone');
eq(parseHello({type: 'snapshot'}, token), null, 'not a hello');

const item = {key: 'k', app: 'iFood', title: 'Pedido a caminho', progress: {value: 2, max: 4}, chrono: {base: 1e12, down: true}};
const [one] = parseSnapshot({type: 'snapshot', items: [item]});
eq([one.app, one.title, one.text, one.progress, one.chrono], ['iFood', 'Pedido a caminho', '', {value: 2, max: 4}, {base: 1e12, down: true}], 'item');
eq(parseSnapshot({type: 'snapshot', items: [{...item, progress: {value: 9, max: 4}}]})[0].progress, {value: 4, max: 4}, 'progress clamped');
eq(parseSnapshot({type: 'snapshot', items: [{...item, progress: {value: 1, max: 0}}]})[0].progress, null, 'zero max');
eq(parseSnapshot({type: 'snapshot', items: [{...item, progress: {indeterminate: true}}]})[0].progress, {indeterminate: true}, 'indeterminate');
eq(parseSnapshot({type: 'snapshot', items: [{...item, chrono: {base: 'x'}}]})[0].chrono, null, 'bad chrono');
eq(parseSnapshot({type: 'snapshot', items: [{...item, title: 'x'.repeat(5000)}]})[0].title.length, 300, 'long title cut');
eq(parseSnapshot({type: 'snapshot', items: [{...item, icon: 'not base64!'}]})[0].icon, '', 'bad icon dropped');
eq(parseSnapshot({type: 'snapshot', items: [{...item, glyph: 'iVBORw0KGgo='}]})[0].glyph, 'iVBORw0KGgo=', 'glyph kept');
eq(parseSnapshot({type: 'snapshot', items: [{...item, glyph: 'not base64!'}]})[0].glyph, '', 'bad glyph dropped');
eq(parseSnapshot({type: 'snapshot', items: [item]})[0].glyph, '', 'no glyph');
eq(parseSnapshot({type: 'snapshot', items: [{...item, color: 'red'}]})[0].color, '', 'bad colour dropped');
eq(parseSnapshot({type: 'snapshot', items: [item, item, {app: 'no key'}, 3, null]}).length, 1, 'duplicates and junk skipped');
eq(parseSnapshot({type: 'snapshot', items: Array.from({length: 50}, (_, i) => ({key: `k${i}`}))}).length, 20, 'capped');
eq(parseSnapshot({type: 'snapshot', items: []}), [], 'empty snapshot clears');
eq(parseSnapshot({type: 'snapshot'}), null, 'no items');
eq(parseSnapshot(hello), null, 'hello is not a snapshot');

print('protocol: ok');
