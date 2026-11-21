// The same names guide the recognizer and repair known Polish transcriptions.
const fold = text => text.toLowerCase().normalize("NFD").replace(/[\u0300-\u036f]/g, "").replace(/ł/g, "l");
const productNames = [
    ["Milky Way", "milki wej", "milky wej", "milki łej", "milky łej", "milki way", "milkyway"],
    ["cordon bleu", "kordon bleu", "kordon blu", "cordon blu", "kordon ble", "cordon ble", "cordon blue", "kordon blue"]
];
const spellings = new Map();
const foreignFoods = new Set(productNames.map(names => fold(names[0])));
for (const variants of productNames) {
    for (const spelling of variants) spellings.set(fold(spelling), variants[0]);
}

function speechHints(typedRows) {
    const hints = ["to wszystko", "dalej", "Piątnica", "serek wiejski", "gramów", "szklanka", ...productNames.map(names => names[0])];
    const seen = new Set(hints.map(fold));
    // Use human-entered spellings as hints on subsequent sessions.
    const portion = /^\d+(?:[.,/]\d+)?(?:\s*(?:kg|mg|dag|g|ml|l|gram(?:ów|y|a)?|szklank[ai]|sztuki?))?\s+/iu;
    for (const row of typedRows) {
        const name = row.trim().replace(portion, "").trim();
        if (name.length > 60 || name.split(/\s+/).length > 5 || !/\p{L}/u.test(name) || seen.has(fold(name))) continue;
        hints.push(name);
        seen.add(fold(name));
        if (hints.length === 100) break;
    }
    return hints;
}

function productWords(transcript) {
    const words = transcript.match(/\d+(?:[.,/]\d+)?|[\p{L}]+(?:[-’'][\p{L}]+)*|[&%½¼¾]|[.,;:!?|\n]/gu) || [];
    const result = [];
    for (let i = 0; i < words.length; i++) {
        const word = fold(words[i]);
        let next = i + 1;
        while (words[next] === "|") next++;
        // A soft acoustic pause can fall inside a name, even across requests.
        const pair = next < words.length && spellings.get(word + " " + fold(words[next]));
        if (pair) {
            result.push(pair);
            i = next;
        } else {
            result.push(spellings.get(word.replace(/-/g, " ")) || words[i]);
        }
    }
    return result;
}

// Used directly by JavaScriptCore on iOS and by the regression tests in Node.
function parseProducts(transcript) {
    const words = productWords(transcript);
    const tokens = words.map(fold);
    const separators = new Set([",", ".", ";", ":", "!", "?", "\n", "dalej"]);
    const numbers = new Map(Object.entries({
        zero: 0, jeden: 1, jedna: 1, jedno: 1, dwa: 2, dwie: 2, trzy: 3, cztery: 4,
        piec: 5, szesc: 6, siedem: 7, osiem: 8, dziewiec: 9, dziesiec: 10,
        jedenascie: 11, dwanascie: 12, trzynascie: 13, czternascie: 14, pietnascie: 15,
        szesnascie: 16, siedemnascie: 17, osiemnascie: 18, dziewietnascie: 19,
        dwadziescia: 20, trzydziesci: 30, czterdziesci: 40, piecdziesiat: 50,
        szescdziesiat: 60, siedemdziesiat: 70, osiemdziesiat: 80, dziewiecdziesiat: 90,
        sto: 100, dwiescie: 200, trzysta: 300, czterysta: 400, piecset: 500,
        szescset: 600, siedemset: 700, osiemset: 800, dziewiecset: 900, tysiac: 1000,
        pol: 0.5, poltora: 1.5, poltorej: 1.5, cwierc: 0.25
    }));
    const measures = /^(?:szklank(?:a|i|e|ek|ach)?|szklanek|lyz(?:ka|ki|ek|ke)|lyzecz(?:ka|ki|ek|ke)|krom(?:ka|ki|ek|ke)|plaster(?:ek|ki|kow|ka|y|ow)?|garsc(?:i)?|porcj(?:a|e|i)|pacz(?:ka|ki|ek|ke)|pusz(?:ka|ki|ek|ke)|butel(?:ka|ki|ek|ke)|kub(?:ek|ki|ka|kow)|sztuk(?:a|i|e)?|opakowan(?:ie|ia)?)$/;
    const metric = new Map();
    for (const [unit, forms] of Object.entries({
        g: "g gram grama gramy gramow", kg: "kg kilogram kilograma kilogramy kilogramow kilo",
        dag: "dag dkg deko dekagram dekagramy dekagramow", mg: "mg miligram miligramy miligramow",
        ml: "ml mililitr mililitra mililitry mililitrow", l: "l litr litra litry litrow"
    })) {
        for (const form of forms.split(" ")) metric.set(form, unit);
    }
    const isUnit = token => metric.has(token) || measures.test(token);
    const isNumber = token => numbers.has(token) || /^(?:\d|[½¼¾])/.test(token || "");
    const food = /^(?:jaj(?:ko|ka|ek)|jaj(?:o|a)|chleb|bulka|mleko|maslo|ser|serek|jogurt|skyr|ryz|makaron|kasza|kurczak|banan(?:y)?|jablk(?:o|a)|gruszk(?:a|i)|pomidor(?:y)?|ogor(?:ek|ki)|ziemniak(?:i)?|woda|kawa|herbata|kefir|twarog|szynka|platki|awokado)$/;
    const connectors = new Set(["z", "ze", "w", "we", "na", "do", "od", "bez", "o", "typu", "smaku", "i", "oraz"]);
    const qualifier = /^(?:procent\w*|%|ziar\w*|tluszcz\w*|wiejsk\w*|naturaln\w*|bial\w*|razow\w*|pelnoziarn\w*|piatnica|zero)$/;
    const countWord = index => isNumber(tokens[index]) || isUnit(tokens[index]);
    let rows = [], parts = [], hasName = false, namedFood = false, previous = "", finished = false;
    function flush() {
        if (parts.length) rows.push(parts.join(" ").replace(/\s+%/g, "%"));
        parts = [];
        hasName = false;
        namedFood = false;
        previous = "";
    }
    for (let i = 0; i < tokens.length; i++) {
        const token = tokens[i];
        const next = tokens[i + 1];
        if (token === "to") {
            let j = i + 1;
            while (j < tokens.length && (tokens[j] === "|" || separators.has(tokens[j]) && tokens[j] !== "dalej")) j++;
            if (tokens[j] === "wszystko") {
                finished = true;
                break;
            }
        }
        if (separators.has(token)) {
            if (token === "." && !hasName && isUnit(previous) && next) continue;
            flush();
            continue;
        }
        if (token === "|") {
            // A recognizer pause is a hint. Keep a quantity with its noun.
            const startsAttribute = isNumber(next) && /^(?:%|procent\w*|ziar\w*)$/.test(tokens[i + 2] || "");
            if (hasName && !connectors.has(previous) && !connectors.has(next) && !qualifier.test(next || "") && !startsAttribute) flush();
            continue;
        }
        if ((token === "i" || token === "oraz") && (hasName || !parts.length) && (countWord(i + 1) || food.test(next) || foreignFoods.has(next))) {
            flush();
            continue;
        }
        const attribute = isNumber(token) && /^(?:%|procent\w*|ziar\w*)$/.test(next || "");
        const beginsQuantity = countWord(i) && !attribute && !(isUnit(token) && isNumber(previous));
        const adjacentNames = foreignFoods.has(previous) && foreignFoods.has(token);
        if (hasName && !connectors.has(previous) && (beginsQuantity || adjacentNames || food.test(token) && (namedFood || previous === "%"))) flush();
        if (numbers.has(token) && !attribute) {
            let value = numbers.get(token);
            let last = value;
            while (numbers.has(tokens[i + 1])) {
                const smaller = numbers.get(tokens[i + 1]);
                if (last < 20 || smaller >= last || (last < 100 && smaller >= 10)) break;
                value += smaller;
                last = smaller;
                i++;
            }
            if (tokens[i + 1] === "i" && tokens[i + 2] === "pol") {
                value += 0.5;
                i += 2;
            }
            parts.push(String(value).replace(".", ","));
        } else {
            parts.push(metric.get(token) || words[i]);
        }
        if (!countWord(i) && token !== "%" && !connectors.has(token)) hasName = true;
        if (food.test(token) || foreignFoods.has(token)) namedFood = true;
        previous = tokens[i];
    }
    flush();
    return { rows, finished };
}

if (typeof module !== "undefined") {
    module.exports = parseProducts;
    module.exports.speechHints = speechHints;
}
