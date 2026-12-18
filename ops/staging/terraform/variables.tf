variable "region" {
  type        = string
  description = "Approved AWS region for this rehearsal."
}

variable "subnet_id" {
  type        = string
  description = "Existing permitted subnet with a route to an internet gateway."
}

variable "ami_id" {
  type        = string
  description = "Pinned Ubuntu 24.04 x86-64 AMI in the selected region. Use an AMI with SSM Agent for Session Manager."
}

variable "instance_type" {
  type        = string
  description = "An x86 T3/T3a instance available in the approved region."
  default     = "t3.medium"

  validation {
    condition     = can(regex("^t3a?\\.", var.instance_type))
    error_message = "Choose a T3 or T3a instance for the Linux/amd64 image and standard CPU credits."
  }
}

variable "ssm_instance_profile" {
  type        = string
  description = "Existing authorized instance profile for AWS Systems Manager. Leave null if using only SSH."
  default     = null
}

variable "ssh_key_name" {
  type        = string
  description = "Existing EC2 key pair name. Leave null for Session Manager only."
  default     = null
}

variable "ssh_source_cidr" {
  type        = string
  description = "Operator's IPv4 address with /32. Leave null for no inbound SSH."
  default     = null

  validation {
    condition     = var.ssh_source_cidr == null ? true : can(cidrnetmask(var.ssh_source_cidr)) && endswith(var.ssh_source_cidr, "/32")
    error_message = "SSH, when enabled, must be restricted to one IPv4 address with /32."
  }
}
