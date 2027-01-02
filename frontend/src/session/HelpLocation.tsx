import { useEffect, useRef, useState } from "react";
import type { ComponentProps } from "react";
import { locatePhone } from "../operations/phoneLocation";
import type { PhonePoint } from "../operations/phoneLocation";
import type { Point } from "../operations/types";
import { VenueMapImage } from "../operations/VenueMap";
import type { Venue } from "./weakNetwork";

type Place = Point | PhonePoint;

/** For a screen reader: without it, moving the point with the arrows says nothing. */
const spokenPlace = ({ x, y }: Point) => `A ${Math.round(x * 100)} % da esquerda e ${Math.round(y * 100)} % do topo do mapa.`;

/** Where the participant is: the phone's location first, the map when it cannot be used (US-23 AC-2). */
export default function HelpLocation({ eventId, map, requestFull, point, busy, pins, unconfirmed, onChange }: {
  requestFull?: (version: number) => void;
  eventId: string; map: Venue; point?: Place; busy: boolean; pins: ComponentProps<typeof VenueMapImage>["pins"];
  /** The point is that of a request that may already have arrived: it stays until the participant changes it (D2). */
  unconfirmed: boolean;
  onChange: (point: Place | undefined, version: number) => void;
}) {
  const phone = point && "source" in point ? point : undefined;
  const [locating, setLocating] = useState(!unconfirmed);
  const [problem, setProblem] = useState<string>();
  const cancelled = useRef(false);
  const status = useRef<HTMLParagraphElement>(null);

  useEffect(() => {
    // Once each time the form opens: a place from before may be old by now.
    if (unconfirmed) return;
    cancelled.current = false;
    setLocating(true);
    onChange(undefined, map.version);
    void locatePhone(navigator.geolocation, map.referencePoints).then(place => {
      if (cancelled.current) return;
      setLocating(false);
      setProblem(place.problem);
      onChange(place.point, map.version);
    });
    return () => { cancelled.current = true; };
  }, []);

  function markByHand(position?: Point) {
    cancelled.current = true;
    setLocating(false);
    onChange(position, map.version);
    // The button that was pressed goes away; the map is the next stop after this text.
    if (!position) status.current?.focus();
  }

  return <div className="help-location">
    {locating && <p>Para a equipa te encontrar, o Farol usa a localização do telemóvel só neste pedido.</p>}
    <p role="status" ref={status} tabIndex={-1}>{locating ? "A procurar a tua posição…"
      : unconfirmed ? `Localização do pedido que não foi confirmado. ${phone ? "Usa «Corrigir»" : "Toca no mapa"} para a mudar.`
      : phone ? `Estás aqui · precisão ± ${phone.accuracyMetres} m`
      : point ? "Localização assinalada."
      : problem ?? "Toca no mapa ou usa as setas e Enter para marcar o local."}
      {point && !phone && !locating && <span className="sr-only"> {spokenPlace(point)}</span>}</p>
    {locating && <button type="button" className="secondary-action" onClick={() => markByHand()}>Assinalar na planta em vez disso</button>}
    {phone && !locating && <button type="button" className="secondary-action" disabled={busy}
      onClick={() => { setProblem(undefined); markByHand(); }}>Corrigir</button>}
    <VenueMapImage eventId={eventId} version={map.version} source={map.image} requestFull={requestFull} point={point} references={map.referencePoints} compact pins={pins}
      onPick={busy || phone ? undefined : markByHand} />
  </div>;
}
