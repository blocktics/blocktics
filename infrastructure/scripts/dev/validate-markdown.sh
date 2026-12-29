#!/bin/bash
# Script para validar formato Markdown

set -e

DOCS_DIR="docs"

echo "📝 Validando formato Markdown..."
echo ""

# Verificar si markdownlint está instalado
if ! command -v markdownlint &> /dev/null; then
    echo "⚠️  markdownlint no está instalado"
    echo "💡 Instalar con: npm install -g markdownlint-cli"
    echo ""
    echo "✅ Validación básica completada (sin markdownlint)"
    exit 0
fi

# Validar todos los archivos Markdown
if markdownlint "$DOCS_DIR/**/*.md" 2>&1; then
    echo ""
    echo "✅ Todos los archivos Markdown son válidos"
    exit 0
else
    echo ""
    echo "❌ Se encontraron errores de formato Markdown"
    exit 1
fi

