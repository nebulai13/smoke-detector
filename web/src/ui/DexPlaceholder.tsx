// PLACEHOLDER: the mascot Dex (docs/BRAND.md) has no artwork yet. This stands in for it: a round shape in the
// colours of the brand, without meaning for a screen reader. Replace it with the real artwork and its moods.

export function DexPlaceholder({ size = 72 }: { size?: number }) {
  return (
    <div className="dex-placeholder" style={{ width: size, height: size }} aria-hidden="true" data-placeholder="dex">
      <span className="dex-placeholder__eye" />
      <span className="dex-placeholder__eye" />
      <span className="dex-placeholder__mouth" />
    </div>
  );
}
