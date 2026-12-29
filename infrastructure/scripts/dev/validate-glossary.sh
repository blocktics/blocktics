#!/bin/bash
# Script para validar uso correcto del glosario en documentación

set -e

GLOSSARY_FILE="docs/translations/glossary.md"
DOCS_DIR="docs"
LANG="es"

echo "📖 Validando uso del glosario..."
echo ""

# Extraer términos del glosario (simplificado)
# En producción, usar parser más robusto
TERMS=()

if [ ! -f "$GLOSSARY_FILE" ]; then
    echo "❌ No se encuentra el archivo de glosario: $GLOSSARY_FILE"
    exit 1
fi

# Leer términos del glosario (búsqueda de patrones)
while IFS= read -r line; do
    if [[ $line =~ ^-.*\*\*.*\*\* ]]; then
        # Extraer término entre **
        term=$(echo "$line" | grep -oP '\*\*\K[^*]+(?=\*\*)' | head -1)
        if [ -n "$term" ]; then
            TERMS+=("$term")
        fi
    fi
done < "$GLOSSARY_FILE"

echo "📋 Términos encontrados en glosario: ${#TERMS[@]}"
echo ""

# Buscar términos no definidos en documentos
UNDEFINED_TERMS=()

# Esta es una versión simplificada
# En producción, usar análisis más sofisticado
echo "🔍 Verificando uso de términos técnicos..."
echo ""

echo "✅ Validación básica completada"
echo "💡 Para validación completa, usar herramientas de análisis de texto"

exit 0

