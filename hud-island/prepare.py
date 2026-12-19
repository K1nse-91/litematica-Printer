from hashlib import sha256
from io import BytesIO
from pathlib import Path
from zipfile import ZipFile

baseline = Path('v8-source/litematica-printer-26.1-26.3-ZzYoK-Island-v8.jar').read_bytes()
if sha256(baseline).hexdigest() != '82053b87eb15f86bc955bc7d5c8ef028e2d5940e31a4b8a8956f507e65d27ae0':
    raise ValueError('Unexpected V8 baseline')
core = 'me/aleksilassila/litematica/printer/config/Configs$Core.class'
with ZipFile(BytesIO(baseline)) as outer:
    for version in ('26.1.2', '26.2', '26.3'):
        jar = outer.read(f'META-INF/jars/{version}-1.0.0+261217.jar')
        with ZipFile(BytesIO(jar)) as inner:
            for path, data in [(Path(version + '.jar'), jar), (Path('build-v7') / version / core, inner.read(core))]:
                if path.exists() and path.read_bytes() != data:
                    raise FileExistsError(f'Refusing to overwrite {path}')
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_bytes(data)
        print(version, 'ready')
