export const drawingColors = [
  { name: 'Blue', value: '#285fc8' },
  { name: 'Black', value: '#171717' },
  { name: 'Red', value: '#dc2626' },
  { name: 'Green', value: '#15803d' },
  { name: 'Purple', value: '#7e22ce' },
] as const;

export const penWidths = [2, 4, 8, 12] as const;
export const outlineWidths = [2, 3, 6, 10] as const;
export const defaultOutlineWidth = 3;

type WidthControl = { levels: readonly number[]; value: number; change: (width: number) => void };

export function DrawingStyleControls({ color, onColor, width }: {
  color: string; onColor: (color: string) => void; width?: WidthControl;
}) {
  return <div className="drawing-style-controls">
    <div className="drawing-colors" role="group" aria-label="Drawing color">
      {drawingColors.map(option => <button key={option.value} type="button" className="icon-target drawing-swatch"
        aria-label={option.name} aria-pressed={option.value === color} title={option.name}
        onClick={() => onColor(option.value)}>
        <span style={{ backgroundColor: option.value }} />
      </button>)}
    </div>
    {width && <label className="drawing-width">
      <span>Stroke width</span>
      <input type="range" min={0} max={width.levels.length - 1} step={1}
        value={width.levels.indexOf(width.value)} aria-valuetext={`${width.value} board units`}
        onChange={event => width.change(width.levels[event.currentTarget.valueAsNumber])} />
      <output aria-hidden="true">{width.value}</output>
    </label>}
  </div>;
}
