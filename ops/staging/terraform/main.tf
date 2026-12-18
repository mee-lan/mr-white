terraform {
  required_version = "~> 1.14.0"

  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "6.26.0"
    }
  }
}

provider "aws" {
  region = var.region

  default_tags {
    tags = {
      Project     = "time-travel-whiteboard"
      Environment = "staging"
    }
  }
}

data "aws_subnet" "staging" {
  id = var.subnet_id
}

resource "aws_security_group" "staging" {
  name_prefix = "whiteboard-staging-"
  description = "Private Whiteboard demo with optional operator SSH"
  vpc_id      = data.aws_subnet.staging.vpc_id
}

resource "aws_vpc_security_group_egress_rule" "outbound" {
  security_group_id = aws_security_group.staging.id
  description       = "Updates, image pulls, and Session Manager"
  ip_protocol       = "-1"
  cidr_ipv4         = "0.0.0.0/0"
}

resource "aws_vpc_security_group_ingress_rule" "operator_ssh" {
  count             = var.ssh_source_cidr == null ? 0 : 1
  security_group_id = aws_security_group.staging.id
  description       = "SSH from the operator's current IPv4 address"
  ip_protocol       = "tcp"
  from_port         = 22
  to_port           = 22
  cidr_ipv4         = var.ssh_source_cidr
}

resource "aws_instance" "staging" {
  ami                         = var.ami_id
  instance_type               = var.instance_type
  subnet_id                   = var.subnet_id
  vpc_security_group_ids      = [aws_security_group.staging.id]
  associate_public_ip_address = true
  iam_instance_profile        = var.ssm_instance_profile
  key_name                    = var.ssh_key_name

  metadata_options {
    http_tokens                 = "required"
    http_put_response_hop_limit = 1
  }

  # The proposed demo uses a T3/T3a host. Standard credits bound burst charges.
  credit_specification {
    cpu_credits = "standard"
  }

  root_block_device {
    delete_on_termination = true
    encrypted             = true
    volume_size           = 20
    volume_type           = "gp3"
  }

  lifecycle {
    precondition {
      condition     = var.ssm_instance_profile != null || var.ssh_source_cidr != null
      error_message = "Supply an existing SSM instance profile or configure restricted operator SSH."
    }
    precondition {
      condition     = (var.ssh_source_cidr == null) == (var.ssh_key_name == null)
      error_message = "Supply the SSH source CIDR and an existing EC2 key pair together."
    }
  }

  tags = { Name = "whiteboard-staging" }
}

output "instance_id" {
  description = "EC2 target for Session Manager or an approved stop/start"
  value       = aws_instance.staging.id
}

output "public_ip" {
  description = "Temporary outbound IPv4 address. Use for SSH only when enabled."
  value       = aws_instance.staging.public_ip
}
