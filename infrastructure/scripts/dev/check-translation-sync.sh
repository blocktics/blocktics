#!/bin/bash
# Script para verificar sincronización de traducciones
# Detecta documentos fuente actualizados sin traducciones actualizadas

set -e

SOURCE_LANG="es"
TARGET_LANGS=("en" "zh-CN")
DOCS_DIR="docs"
OUT_OF_SYNC=0

echo "🔍 Verificando sincronización de traducciones..."
echo ""

# Función para comparar archivos
check_file_sync() {
    local source_file=$1
    local target_lang=$2
    
    # Obtener ruta relativa desde docs/
    local rel_path=${source_file#docs/$SOURCE_LANG/}
    local target_file="docs/$target_lang/$rel_path"
    
    if [ ! -f "$target_file" ]; then
        echo "❌ FALTA: $target_file"
        OUT_OF_SYNC=$((OUT_OF_SYNC + 1))
        return 1
    fi
    
    # Comparar timestamps (simplificado - en producción usar hash de contenido)
    local source_time=$(stat -f "%m" "$source_file" 2>/dev/null || stat -c "%Y" "$source_file" 2>/dev/null)
    local target_time=$(stat -f "%m" "$target_file" 2>/dev/null || stat -c "%Y" "$target_file" 2>/dev/null)
    
    if [ "$source_time" -gt "$target_time" ]; then
        echo "⚠️  DESACTUALIZADO: $target_file (fuente modificado: $(date -r "$source_time" +%Y-%m-%d))"
        OUT_OF_SYNC=$((OUT_OF_SYNC + 1))
        return 1
    fi
    
    return 0
}

# Buscar todos los archivos .md en el idioma fuente
find "$DOCS_DIR/$SOURCE_LANG" -name "*.md" -type f | while read -r source_file; do
    for target_lang in "${TARGET_LANGS[@]}"; do
        check_file_sync "$source_file" "$target_lang"
    done
done

echo ""
if [ $OUT_OF_SYNC -eq 0 ]; then
    echo "✅ Todas las traducciones están sincronizadas"
    exit 0
else
    echo "❌ Se encontraron $OUT_OF_SYNC documentos desincronizados"
    exit 1
fi

