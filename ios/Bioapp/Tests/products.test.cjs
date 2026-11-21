const { test } = require("node:test");
const assert = require("node:assert/strict");
const parse = require("../Bioapp/ProductParser.js");

const sample = ["200 gram serka wiejskiego Piątnica", "szklanka Coca-Coli",
    "20 gram masła", "100 gram makaronu", "50 gram ryżu", "150 gram kurczaka"];
const expected = sample.map(row => row.replace(" gram ", " g "));
for (const separator of [", ", " ", " | ", " dalej "]) {
    test("Sześć pozycji, separator " + JSON.stringify(separator), () => {
        assert.deepEqual(parse(sample.join(separator) + " to wszystko"), { rows: expected, finished: true });
    });
}
const cases = [
    ["200 gram masła dalej 2 jajka dalej 150 gram serka wiejskiego", ["200 g masła", "2 jajka", "150 g serka wiejskiego"], false],
    ["Dwieście pięćdziesiąt gramów ryżu dwie szklanki mleka i pół kilograma masła to wszystko", ["250 g ryżu", "2 szklanki mleka", "0,5 kg masła"], true],
    ["1,5 l wody 0.25 kg ryżu pół szklanki kefiru", ["1,5 l wody", "0.25 kg ryżu", "0,5 szklanki kefiru"], false],
    ["mleko 2% chleb", ["mleko 2%", "chleb"], false],
    ["mleko 2% 200g sera 2 jajka", ["mleko 2%", "200 g sera", "2 jajka"], false],
    ["chleb 7 ziaren, masło, jogurt naturalny", ["chleb 7 ziaren", "masło", "jogurt naturalny"], false],
    ["jogurt z mango i marakują oraz dwa jajka", ["jogurt z mango i marakują", "2 jajka"], false],
    ["ryż | hummus | tahini", ["ryż", "hummus", "tahini"], false],
    ["200 gram | serka | wiejskiego Piątnica | szklanka | wody", ["200 g serka wiejskiego Piątnica", "szklanka wody"], false],
    ["chleb mleko masło", ["chleb", "mleko", "masło"], false],
    ["jeden i pół litra wody", ["1,5 l wody"], false],
    ["2 jajka, DALEJ! 2 jajka. To | wszystko! pomiń to", ["2 jajka", "2 jajka"], true],
    ["to wszystko", [], true],
    ["  dalej ... ", [], false],
    ["risotto wszystkowar", ["risotto wszystkowar"], false],
    ["pesto wszystkożercy", ["pesto wszystkożercy"], false],
    ["sałatka z kurczakiem i ryżem", ["sałatka z kurczakiem i ryżem"], false],
    ["jajka to", ["jajka to"], false],
    ["20 g masła, i dwie kromki chleba", ["20 g masła", "2 kromki chleba"], false],
    ["kawa z 50 ml mleka 2 jajka", ["kawa z 50 ml mleka", "2 jajka"], false],
    ["1 milky wej 200 gram cordon bleu to wszystko", ["1 Milky Way", "200 g cordon bleu"], true],
    ["jeden MILKI ŁEJ dalej dwieście gramów kordon blu", ["1 Milky Way", "200 g cordon bleu"], false],
    ["1 milky | wej 200 g kordon | bleu", ["1 Milky Way", "200 g cordon bleu"], false],
    ["1 milky-way i cordon blue", ["1 Milky Way", "cordon bleu"], false],
    ["milkyway cordon bleu", ["Milky Way", "cordon bleu"], false],
    ["baton Milky Way dalej kotlet cordon bleu", ["baton Milky Way", "kotlet cordon bleu"], false],
    ["milky dalej wej", ["milky", "wej"], false],
    ["milky wejście 200 g kordonka", ["milky wejście", "200 g kordonka"], false],
    ["200 g peanut butter 1 Ben & Jerry’s", ["200 g peanut butter", "1 Ben & Jerry’s"], false],
    ["jajka to. Wszystko", ["jajka"], true]
];
for (const [input, rows, finished] of cases) {
    test(input, () => assert.deepEqual(parse(input), { rows, finished }));
}

test("Podpowiedzi zawierają marki i nazwy z wpisów ręcznych bez ilości", () => {
    const hints = parse.speechHints(["200g Peanut Butter", "2 peanut butter", "1 Milky Way", "100 gramów Monterey Jack", "123", ""]);
    assert.ok(hints.includes("Milky Way") && hints.includes("cordon bleu"));
    assert.ok(hints.includes("Peanut Butter") && hints.includes("Monterey Jack"));
    assert.equal(hints.filter(h => h.toLowerCase() === "peanut butter").length, 1);
    assert.equal(hints.filter(h => h === "Milky Way").length, 1);
    assert.ok(!hints.includes("123"));
});
test("Limit podpowiedzi Apple, z zachowaniem komend", () => {
    const hints = parse.speechHints(Array.from({length: 200}, (_, i) => "Brand " + i));
    assert.equal(hints.length, 100);
    assert.ok(hints.includes("to wszystko") && hints.includes("dalej"));
});
