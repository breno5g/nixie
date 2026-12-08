// Run with: gjs -m tests/format.test.js
import {barValue, cardValue, clock, inBar, numberParts, percent, spoken, ticks} from '../extension/nixie@breno5g/format.js';
import {columns} from '../extension/nixie@breno5g/glyphs.js';

const eq = (actual, expected, what) => {
    if (JSON.stringify(actual) !== JSON.stringify(expected))
        throw new Error(`${what}: got ${JSON.stringify(actual)}, expected ${JSON.stringify(expected)}`);
};

eq(clock(291_000), '04:51', 'minutes and seconds');
eq(clock(291_999), '04:51', 'rounds down like Chronometer');
eq(clock(3_723_000), '1:02:03', 'past an hour');
eq(clock(-5000), '00:00', 'ended countdown waits at zero');

const now = 1_000_000_000_000;
const timer = {key: 't', app: 'Clock', title: 'Timer', text: '5 m / 22:08', chrono: {base: now + 291_000, down: true}};
const stopwatch = {key: 's', app: 'Clock', title: 'Stopwatch', chrono: {base: now - 75_000, down: false}};
const ifood = {key: 'i', app: 'iFood', title: 'Pedido a caminho', text: 'Chega em 12 min', progress: {value: 2, max: 4}};
const maps = {key: 'm', app: 'Maps', title: 'Vire à direita', short: '350 m', progress: {value: 10, max: 100}};
const plain = {key: 'p', app: 'Uber', title: 'Motorista a caminho', progress: {indeterminate: true}};
const nameless = {key: 'n', app: 'Some App', title: ''};

eq(barValue(timer, now), '04:51', 'timer counts down');
eq(barValue(stopwatch, now), '01:15', 'stopwatch counts up');
eq(barValue(maps, now), '350 m', 'short text before progress');
eq(barValue(ifood, now), '50%', 'progress');
eq(barValue(plain, now), 'Motorista a caminho', 'indeterminate progress shows the title');
eq(barValue(nameless, now), 'Some App', 'no title: the app name');
eq(percent({value: 1, max: 3}), 33, 'whole percent');
eq(percent({indeterminate: true}), null, 'no percent when indeterminate');

const five = [timer, ifood, maps, plain, nameless];
eq([inBar(five, 'each').shown.length, inBar(five, 'each').more], [3, 2], 'each: three, then +2');
eq([inBar(five, 'newest').shown.map(i => i.key), inBar(five, 'newest').more], [['t'], 4], 'newest: one, then +4');
eq(inBar(five, 'count'), {shown: [], more: 0}, 'count: nothing per item');
eq(inBar([ifood], 'each'), {shown: [ifood], more: 0}, 'one item: no +N');
eq(inBar(five, 'bogus').shown.length, 3, 'unknown mode falls back to each');

eq(ticks([ifood, maps]), false, 'no timer, no tick');
eq(ticks([ifood, timer]), true, 'a timer ticks');
eq(spoken(timer, now), 'Clock, Timer, 5 m / 22:08, 04:51', 'spoken');

eq(numberParts('350 m'), {number: '350', unit: 'm'}, 'number with unit');
eq(numberParts('04:51'), {number: '04:51', unit: ''}, 'time');
eq(numberParts('50%'), {number: '50%', unit: ''}, 'percent');
eq(numberParts('Chega em 12 min'), null, 'words stay text');
eq(numberParts(''), null, 'empty');
eq(cardValue(timer, now), '04:51', 'card: timer');
eq(cardValue(maps, now), '350 m', 'card: numeric short text');
eq(cardValue(ifood, now), '50%', 'card: progress');
eq(cardValue(plain, now), null, 'card: no number, no value line');
eq(cardValue({...ifood, short: 'Chega em 12 min'}, now), '50%', 'card: wordy short text falls back to progress');

eq(columns('04:51'), 5 + 5 + 1 + 5 + 5 + 4, 'dot columns: glyphs plus one gap between each');
eq(columns(''), 0, 'no dots');

print('format: ok');
