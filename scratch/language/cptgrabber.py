from forbantearny.config import resource_path
import json
import html
import sys

def extract_user_messages_to_html(data, output_html_filepath):
    
    # Standardize input to a list of conversation objects
    if isinstance(data, dict):
        conversations = [data]
    elif isinstance(data, list):
        conversations = data
    else:
        raise ValueError("Invalid JSON format. Expected an object or a list of objects.")

    html_lines = [
        "<!DOCTYPE html>",
        "<html lang=\"en\">",
        "<head>",
        "    <meta charset=\"UTF-8\">",
        "    <title>Extracted User Messages</title>",
        "</head>",
        "<body>"
    ]

    for conv in conversations:
        conv_id = conv.get("conversation_id") or conv.get("id") or "Unknown_ID"
        mapping = conv.get("mapping", {})

        # Collect user messages
        user_messages = []
        for node_id, node_data in mapping.items():
            if not isinstance(node_data, dict):
                continue
            
            message = node_data.get("message")
            if not message or not isinstance(message, dict):
                continue
            
            author = message.get("author") or {}
            if author.get("role") == "user":
                content = message.get("content") or {}
                parts = content.get("parts", [])
                
                # Combine content parts into a single string
                text_parts = []
                for part in parts:
                    if isinstance(part, str):
                        text_parts.append(part)
                    elif isinstance(part, dict) and "text" in part:
                        text_parts.append(part["text"])
                
                full_text = "\n".join(text_parts).strip()
                if full_text:
                    create_time = message.get("create_time") or 0
                    user_messages.append((create_time, full_text))

        # Sort messages chronologically by timestamp
        user_messages.sort(key=lambda x: x[0])

        # Write conversation section if user messages exist
        if user_messages:
            html_lines.append(f"    <h2>Conversation ID: {html.escape(str(conv_id))}</h2>")
            for _, text in user_messages:
                # Escape characters like <, >, &, etc., and preserve basic line breaks if present
                escaped_text = html.escape(text).replace("\n", "<br>")
                html_lines.append(f"    <p>{escaped_text}</p>")

    html_lines.append("</body>")
    html_lines.append("</html>")

    # Output to the designated file
    with open(output_html_filepath, 'w', encoding='utf-8') as f:
        f.write("\n".join(html_lines))

if __name__ == "__main__":

    with open(str(resource_path('runtime') / 'conversations-000.json')) as f:
        data = json.load(f)

    with open(str(resource_path('runtime') / 'conversations-001.json')) as f:
        data.extend(json.load(f))

    output_file =  str(resource_path('runtime') / 'user_messages.html')
    
    extract_user_messages_to_html(data, output_file)
    print(f"User messages successfully extracted to '{output_file}'.")
