import { useEffect, useRef, useState } from "preact/hooks";
import { lengthText } from "./Ending";
import type { SeatId, Statistics, Table } from "./protocol";
import type { Words } from "./words";

/** How a finished game went. */
export function Results({ table, statistics, words, me }: { table: Table; statistics: Statistics; words: Words; me: SeatId }) {
  const [picked, setPicked] = useState(me);
  const { standings, earners } = statistics;
  const most = earners.length ? earners[0]!.rent : 1;
  return (
    <>
      <section>
        <h2>Final positions</h2>
        <ol class="list places">
          {standings.map(({ player, worth, out }, at) => (
            <li key={player}>
              <span>
                {at + 1}. <strong>{words.name(player)}</strong>
              </span>
              <span class="figures">{out ? "Out of the game" : <strong>{words.money(worth)}</strong>}</span>
            </li>
          ))}
        </ol>
      </section>
      <section>
        <h2>What {words.name(picked)} was worth</h2>
        <div class="chips" role="group" aria-label="Show a player">
          {table.seats.map((seat) => (
            <button key={seat.id} type="button" aria-pressed={seat.id === picked} onClick={() => setPicked(seat.id)}>
              {seat.name}
            </button>
          ))}
        </div>
        <Worth table={table} statistics={statistics} words={words} picked={picked} />
      </section>
      {earners.length > 0 && (
        <section>
          <h2>Property that earned the most rent</h2>
          <ul class="plain-list earners">
            {earners.map(({ property, rent }) => (
              <li key={property}>
                <span>{words.property(property)}</span>
                <span class="bar">
                  <i style={{ width: `${(rent / most) * 100}%` }} />
                  <strong>{words.money(rent)}</strong>
                </span>
              </li>
            ))}
          </ul>
        </section>
      )}
    </>
  );
}

const HEIGHT = 190;
const TOP = 14;
const BOTTOM = 26;

/** Round numbers from 0 to just past the highest value. */
export function scale(highest: number): number[] {
  const rough = Math.max(highest, 1) / 3;
  const size = Math.pow(10, Math.floor(Math.log(rough) / Math.LN10));
  const step = Math.max(1, [1, 2, 5, 10].filter((many) => many * size >= rough)[0]! * size);
  const ticks = [0];
  while (ticks[ticks.length - 1]! < highest) ticks.push(ticks[ticks.length - 1]! + step);
  return ticks.length > 1 ? ticks : [0, step];
}

/** One player's line stands out, and the others are there to compare with. */
function Worth(props: { table: Table; statistics: Statistics; words: Words; picked: SeatId }) {
  const { table, statistics, words, picked } = props;
  const { worth } = statistics;
  const box = useRef<HTMLDivElement>(null);
  const [width, setWidth] = useState(320);
  const [at, setAt] = useState<number | null>(null);
  useEffect(() => {
    const measure = () => box.current && setWidth(box.current.clientWidth);
    measure();
    window.addEventListener("resize", measure);
    return () => window.removeEventListener("resize", measure);
  }, []);

  const ticks = scale(Math.max(...worth.map((moment) => Math.max(...moment.worth))));
  const top = ticks[ticks.length - 1]!;
  const left = Math.max(...ticks.map((tick) => words.money(tick).length)) * 7.5 + 8;
  const last = worth.length - 1;
  const minutes = worth[last]!.minute;
  // A very short game has no minutes to spread the points over.
  const x = (index: number) =>
    left + (width - left - 8) * (minutes > 0 ? worth[index]!.minute / minutes : index / Math.max(last, 1));
  const y = (value: number) => TOP + (HEIGHT - TOP - BOTTOM) * (1 - value / top);
  const line = (seat: number) => worth.map((moment, index) => `${x(index)},${y(moment.worth[seat]!)}`).join(" ");
  const chosen = table.seats.map((seat) => seat.id).indexOf(picked);
  const shown = at === null ? last : at;
  const value = worth[shown]!.worth[chosen]!;

  const point = (event: PointerEvent) => {
    const from = event.clientX - box.current!.getBoundingClientRect().left;
    let nearest = 0;
    for (let index = 0; index <= last; index++)
      if (Math.abs(x(index) - from) <= Math.abs(x(nearest) - from)) nearest = index;
    setAt(nearest);
  };

  return (
    <div class="worth" ref={box}>
      <p class="reading">
        <strong>{words.money(value)}</strong> {shown === last ? "at the end" : `after ${timeText(worth[shown]!.minute)}`}
      </p>
      <svg
        width={width}
        height={HEIGHT}
        role="img"
        aria-label={`Line chart. ${words.name(picked)} began with ${words.money(worth[0]!.worth[chosen]!)} and ended with ${words.money(worth[last]!.worth[chosen]!)}. The figures are in the table below.`}
        onPointerDown={point}
        onPointerMove={point}
        onPointerLeave={() => setAt(null)}
      >
        {ticks.map((tick) => (
          <g key={tick}>
            <line class="grid" x1={left} x2={width - 8} y1={y(tick)} y2={y(tick)} />
            <text x={left - 6} y={y(tick) + 4} text-anchor="end">
              {words.money(tick)}
            </text>
          </g>
        ))}
        <text x={left} y={HEIGHT - 6}>
          Start
        </text>
        <text x={width - 8} y={HEIGHT - 6} text-anchor="end">
          {minutes > 0 ? timeText(minutes) : "End"}
        </text>
        {table.seats.map((seat, index) => seat.id !== picked && <polyline key={seat.id} class="other" points={line(index)} />)}
        <polyline class="chosen" points={line(chosen)} />
        {at !== null && <line class="cross" x1={x(at)} x2={x(at)} y1={TOP} y2={HEIGHT - BOTTOM} />}
        <circle cx={x(shown)} cy={y(value)} r={5} />
      </svg>
      {table.seats.length > 1 && <p class="quiet">The grey lines are the other players.</p>}
      <details>
        <summary>Show as a table</summary>
        <div class="scroll" tabIndex={0} role="region" aria-label="What everyone was worth">
          <table class="rents">
            <thead>
              <tr>
                <th scope="col">Time</th>
                {table.seats.map((seat) => (
                  <th key={seat.id} scope="col">
                    {seat.name}
                  </th>
                ))}
              </tr>
            </thead>
            <tbody>
              {worth
                .filter((_, index) => index === last || index % Math.ceil(worth.length / 12) === 0)
                .map((moment, index) => (
                  <tr key={index}>
                    <th scope="row">{timeText(moment.minute)}</th>
                    {moment.worth.map((amount, seat) => (
                      <td key={seat}>{words.money(amount)}</td>
                    ))}
                  </tr>
                ))}
            </tbody>
          </table>
        </div>
      </details>
    </div>
  );
}

const timeText = (minutes: number) => (minutes === 0 ? "0 minutes" : lengthText(minutes));
